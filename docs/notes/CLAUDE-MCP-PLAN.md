# Phase 8: Welly as an MCP server for Claude

Planned 2026-12-14. This is a plan only: nothing here is built yet.

**What I asked for:** an AI agent link (MCP), so Claude can find and change things on the TV directly instead of
going through the TV and scrolling all the way down to a setting. It's a major add-on, so it should be done
thoroughly and look amazing.

---

## 0. The short version

Welly already has a small Claude link:
- `ToolServer.java` serves Welly's tools on port 7080.
- `tools/tv_mcp.py` turns them into an MCP server (PR 76).

Today that link can't do the things that make me scroll through the TV:

| Can't today | Why it matters |
|---|---|
| No access to **Welly's own Settings** (125+ rows, 7 sections, 15 pages) | Everything in Settings is still reached by pressing ↓ over adb |
| Can't **see the screen** in a structured way | No way to tell which tab is open, what has focus, or whether a sheet is showing |
| Can't **press remote keys** or read the app's **logs** | Testing still means opening a terminal and using adb |
| Pairs only through **Phone Remote's secret in the URL** | One shared secret, visible in config files, and no per-computer control |
| Only speaks **MCP 2025-06-18** | The current spec is **2026-07-28**, and Claude Code 2.1.292+ asks for it by default. The bridge may already connect and show **zero tools** (needs checking) |
| **No UI** in Claude, and nothing on the TV shows Claude is acting | Changes happen invisibly, with no undo |

**The plan:** the TV speaks MCP itself (current spec, plus the old one for older clients), with these parts:
1. **A Settings catalog**, so `tv_find_setting("clock colour")` answers in one call and `tv_show_setting` flies the TV straight to that row with a glow.
2. **Agent tools** that replace adb work: screen, keys, logs, apps, Dock, wallpaper.
3. **A Connect Claude page** on the TV: a pairing code, a per-computer token kept in the Mac's Keychain, read-only or full access per computer, an activity log, and a kill switch.
4. **On-TV feedback**: a Claude activity in the dynamic dot, a glass toast with **Undo** for every change, and the Settings beacon.
5. **A live TV Remote card inside Claude Desktop** (MCP Apps): mirror, d-pad, volume, now playing and a setting search.
6. **The same catalog for Welly**, so "Welly, turn on widgets" works by voice too.

7. **Everything else in the app**: profiles, messages on the TV ("dinner's ready"), Notifications, Screen Time, Recent Apps, the screensaver, Sounds, photos, Lyrics, the lock screen, Welly's memory, Unavailable reasons, updates and a one-call diagnosis.
8. **Mac-side tools**: send photos, make Clock Scenes, write Your Cards and import watch history from files on the Mac.
9. **A coverage test**: every Home tile, Welly tool and Settings row has a tool or a written reason not to. A new feature can't quietly miss the MCP.
10. **Evals**: 60 real asks run against a fake TV, so tool names and descriptions are tuned by measurement, not guesswork.

Seven phases (plus 4b), about 10 PRs.

---

## 1. What exists today (so we build on it, not beside it)

| Piece | Where | What it does |
|---|---|---|
| Tool server | `ToolServer.java` (246 lines), in `:home`, port 7080–7089 | `GET /<secret>/tools`, `POST /<secret>/tool/<name>`, `POST /<secret>/ask`. Answers only private addresses, at most 2 at once, 4 KB bodies. Open only while Phone Remote is on |
| Welly's tools | `WellyTools.java` (1,902 lines), `schema()` | About 33 public tools: search, open titles, My List, what's playing, Continue Watching, listings, scores, weather, cast, InSight, Catch Me Up, Family Pick, lights, scenes, Home Assistant, move to another TV, apps, inputs, sleep timer, reminders, media, volume, brightness, screen off, Do Not Disturb, close app, YouTube, the TV's settings pages, status, remember. Hidden from the schema: `watch_tab`, `lights_state`, `wake_info`, `for_you`, `play_here` |
| Bridge | `tools/tv_mcp.py` (124 lines, stdlib), `tools/test_tv_mcp.py` | stdio JSON-RPC, protocol 2025-06-18, tools only. Finds the port, forwards calls, wraps results as text |
| Screen capture | `PhoneRemote.frame/capture` in `:keys` | `screencap` through the TV's own ADB, a 960 px JPEG (DRM video is black). DuoRemote's mirror uses it |
| Settings model | `SettingsActivity.SettingsView` (5,465 lines) | Row ids `R_*`, sections `S_*`, pages `P_*`. Per row: `rowName(id)` (125 cases), `rowState(id)`, `enumChoices(id)`, `enumNow(id)`, `activateRow(id)`, `pickEnum()`; `openSection(s, row)` jumps to a row |
| On-TV feedback | `HomeView.showToast`, Undo toast (Wave I), dynamic dot `lives` (DESIGN-DYNAMIC-DOT.md), `Sheet` (Wave C), `Spoken.say` (Wave H) | All reusable as they are |
| Logging | `AppLog.w` → `Log.i("Welly", …)` | No in-app buffer; logs are read with `adb logcat -s Welly` |

---

## 2. What the research says (2026-12-14, sources in §13)

1. **Spec 2026-07-28 is current.** It is stateless:
   - no `initialize` handshake, no session id, no `ping`;
   - every request carries `_meta` (protocol version, client capabilities, client info);
   - servers must answer `server/discover`, and results carry `resultType: "complete"`;
   - lists have `ttlMs`, and tools come back in a fixed order.

   Older clients still send `initialize`, so a **dual-era** server answers both kinds from one endpoint. Claude Code
   2.1.292 asks local servers for the new version by default (`MCP_PROTOCOL_NEGOTIATION=legacy` reverts it).
2. **Streamable HTTP**: one POST endpoint, answering JSON or a stream scoped to that one request.
   - `MCP-Protocol-Version`, `Mcp-Method` and `Mcp-Name` headers.
   - Change notifications come over `subscriptions/listen`.
   - **Origin must be checked** (DNS rebinding), and the secret belongs in an `Authorization` header, not the URL.
3. **Tools** can carry:
   - `title`, `icons`, `outputSchema`/`structuredContent`, and image content in results;
   - annotations: `readOnlyHint`, `destructiveHint`, `idempotentHint`, `openWorldHint`. Claude uses these to decide when to ask the person first.

   OAuth is optional and skipped for LAN or stdio servers.
4. **MCP Apps** (`io.modelcontextprotocol/ui`, stable since 2026-01-26):
   - What it is: a tool links to a `ui://` HTML resource, and Claude draws it as an interactive card.
   - Where it renders: claude.ai, Claude Desktop (local stdio servers included) and the mobile apps. Claude Code shows only text.
   - The card talks to the host over postMessage and calls tools through it. It can't fetch the TV's `http://192.168…` directly (sandboxed HTTPS origin), so the card calls **app-only tools** (`_meta.ui.visibility: ["app"]`), hidden from the model.
5. **Tool design guidance** (Anthropic, "Writing tools for agents"; the connector review criteria):
   - A few workflow tools rather than one per endpoint, and **search instead of list**.
   - A name prefix (`tv_`); read and write tools kept apart; no catch-all tool with a `method` argument.
   - Human-readable results, errors the model can act on, keywords at the start of descriptions.
   - Claude Code cuts tool output at about 25k tokens.
6. **Reach.** claude.ai and the phones connect from Anthropic's cloud, so they **can't reach a LAN address**. Claude Code and Claude Desktop on the Mac can.
7. **Shipping to Desktop:** `.mcpb` bundles install with a double-click and have masked fields for secrets.
8. **Others worth learning from:**
   - MiddlePoint's mcp-on-android-tv (on the TV: apps, screenshots, keys);
   - androidtvmcp (the TV remote protocol);
   - Home Assistant's official MCP server (tool sets, a read-only mode, a context snapshot resource).

   None has a settings catalog, on-TV feedback or a UI card. That is where Welly can stand out.

---

## 3. Decisions (and why)

**D1. The TV speaks MCP itself; the Python bridge becomes a thin pipe.** A new `Mcp.java` beside `ToolServer`
answers `POST /mcp`. The bridge `tv_mcp.py` passes stdio to HTTP word for word, and adds the token from the Keychain
and the TV's current address.

Why not keep all the MCP logic in Python?
- The TV knows its own state, settings and screen, so a single implementation lives there.
- DuoRemote, Phone Remote and any other client on the home network get the same API.
- The bridge stays small enough to never need changing.

**D2. Dual-era from day one.** `server/discover` plus `_meta` requests (2026-07-28), and `initialize`/`ping`
(2025-06-18 and 2025-11-25) on the same endpoint. That fixes the possible "zero tools" problem with today's Claude Code.

**D3. Pair per computer; never use the shared Phone Remote secret.**
- The TV shows a code; the computer gets its own 256-bit token.
- The token goes in an `Authorization: Bearer` header and is stored in the **macOS Keychain** by the bridge. It never appears in chat, files, URLs or logs.
- Each computer can be read-only or full, and can be forgotten on its own.
- The Phone Remote secret keeps working for DuoRemote and the phone page only.

**D4. Search, don't list.** The Settings catalog is reached through `tv_find_setting(query)`, which returns the best
5 matches with key, path, value and choices. `tv_get_setting` and `tv_set_setting` take stable string keys. The whole
catalog is also a resource for clients that want it.

**D5. One source of truth for Settings.** The catalog is built from the same row code Settings draws with:
- `rowName`, `rowState`, `enumChoices` and `enumNow` move out of `SettingsView` into a headless `SettingsRows` class, and Settings calls it;
- a new `apply(key, value)` does what `pickEnum`/`activateRow` do, side effects included (restarts, permission grants, broadcasts).

A Java test fails if a visible row has no stable key, so the catalog and the screen can't drift apart.

**D6. Four safety tiers, enforced on the TV, not trusted to the client:**

| Tier | Examples | Rule |
|---|---|---|
| **Read** | status, screen, find/get setting, apps, logs, weather | `readOnlyHint: true`. Allowed for read-only computers |
| **Act** | volume, open app, media, lights, show setting, Dock moves, most settings | Full-access computers only. A glass toast with **Undo** for each change |
| **Careful** | screen off, close app, sleep timer, Original-TV-adjacent rows, Home Assistant climate | `destructiveHint: true`, so Claude asks the person first. The toast stays longer |
| **Never** | passcodes and App Lock, Kids limits, profiles' manager rows, Reset, the switch to Original TV, install/uninstall, keys and secrets, **the TV's picture, sound, network and account settings** (CLAUDE.md "Always") | Not offered at all, and refused by key if sent. Rows behind the manager passcode answer "needs the manager's passcode on the TV" |

**D7. The person stays in control, visibly.**
- While a computer has acted in the last minute, the dynamic dot shows a **Claude** activity (a sparkle symbol, "Claude").
- OK on it opens "Pause Claude for 10 minutes", and the TV answers every call with "paused on the TV" until then.
- An activity log in Settings keeps the last 100 actions.

**D8. Claude Desktop gets the card; Claude Code gets text and images.** claude.ai and the phones are left out. They
would need a cloud relay that opens the TV to the internet, which goes against the house rules (LAN only, nothing
exposed).

**D9. Welly uses the same catalog.** Welly gets `find_setting`/`set_setting` too, under the same tiers, so "Welly,
turn on the widgets" works without any scrolling.

**D10. Google TV first.** LG and Samsung: the web app can't open a listening socket (Tizen can't at all; webOS's JS
service might). That's a later, separate phase, not this one.

---

## 4. The tools (the API Claude sees)

All prefixed `tv_`, each with a `title`, annotations, an `outputSchema` where the answer is structured, and a 64 px
PNG icon. About **40 model tools**, grouped into tool sets (§4.3d), so a computer sees about 15 by default. Plus **4 app-only tools** for the card.

### 4.1 Settings (the reason for all this)

| Tool | Tier | In | Out |
|---|---|---|---|
| `tv_find_setting` | Read | `query`, optional `limit` (5) | Matches, each with `key`, `title`, `path` ("Settings › Appearance & Startup › Clock Colour"), `kind` (toggle/choice/number/text/action/page), `value`, `choices`, `available` (and why not), `protected` |
| `tv_get_setting` | Read | `key` | One entry as above, plus its footer text |
| `tv_set_setting` | Act/Careful | `key`, `value` | The new value, what changed, and an `undo` handle. Refused with a reason for Never or protected rows, and for rows Unavailable on this TV |
| `tv_show_setting` | Act | `key` | Opens Settings on the TV at that row, glowing, so the person sees it. Uses `openSection(s, row)` plus the beacon (§6.3) |
| `tv_undo` | Act | `handle` | Puts the setting back, the same as Undo on the toast |

How `tv_find_setting` matches:
- the English title, the TV's own language title, the footer, the path and the choice names;
- plus a small synonym table (`dark mode`→Theme, `screen saver`→Screensaver, `clock color`→Clock Colour, `kids`→Profiles › Allowed Apps, `24 hour`→Clock…);
- scoring: whole-word, then prefix, then fuzzy (edit distance ≤ 2), with the best section winning a tie.

The synonyms live in `assets/settings-synonyms.json`, so they can grow without code.

### 4.2 Seeing and touching the TV (what replaces adb from the Mac)

| Tool | Tier | What it does |
|---|---|---|
| `tv_status` | Read | Structured state: power, volume, brightness, what's playing, profile, tab, sleep timer, Do Not Disturb, network, Welly version, uptime, free memory, Performance mode. The current `tv_status`, made structured |
| `tv_screen` | Read | What's on screen: the front app or Welly screen, the tab, the open sheet or overlay, the **focused item's label and position**, the visible rows. Optional `picture: true` adds the screenshot as image content (960 px JPEG; DRM video is black). The structure comes from Welly's own state, the picture from `PhoneRemote.capture` |
| `tv_press` | Act | Remote keys: `keys` (up/down/left/right/ok/back/home/play/menu…, up to 20), `hold_ms`. Sent through the TV's ADB (`input keyevent`) where it works, and straight to Welly's own window when it's in front. Returns the new `tv_screen` |
| `tv_type` | Act | Text into the focused field (Welly, Search, City) |
| `tv_apps` | Read | Installed apps (name, package, on Dock, in a folder, locked, hidden), filterable |
| `tv_open` / `tv_close` | Act / Careful | Apps, inputs, Live TV, Welly screens (Settings, Recents, All Apps, Welly). Today's `launch_app`, `input` and `close_app` |
| `tv_dock` | Act | `get`, `move(app, to)`, `add`, `remove`, `folder(name, apps)`. The same code as move mode and the move menu |
| `tv_wallpaper` | Act | `list` (with names and parts of day), `set(id)`, `clock_colour` |
| `tv_logs` | Read (developer) | The app's last N log lines (all processes, through ADB `logcat -d -s Welly`), filterable by text. Secrets never appear: AppLog never logs them, and a filter double-checks for 32+ hex runs and `key=` |
| `tv_perf` | Read (developer) | Performance mode, the last benchmark, frame timings (`dumpsys gfxinfo`'s percentiles), memory |

### 4.3 Everything Welly can already do

Kept as they are, renamed with the prefix, and given titles and annotations:
- `tv_search_titles`, `tv_open_title`, `tv_my_list`, `tv_continue_watching`;
- `tv_media` (today's `music`), `tv_volume`, `tv_brightness`, `tv_sleep_timer`, `tv_do_not_disturb`, `tv_screen_off` (Careful);
- `tv_lights`, `tv_scene`, `tv_home`, `tv_reminder`;
- `tv_weather`, `tv_scores`, `tv_whats_on`, `tv_insight`, `tv_catch_up`, `tv_family_pick`, `tv_move_to_tv`, `tv_youtube`.

To keep the count down, the information tools (weather, scores, listings, InSight, Catch Me Up, recap) become one
read tool, `tv_info(kind, …)`. Separate read and write tools stay separate.

### 4.3b The rest of Welly (new tools, so nothing in the app is out of reach)

| Tool | Tier | What it covers |
|---|---|---|
| `tv_profiles` | Read / Act | Lists profiles (name, character, kids or not, which is current). Switches profile. Leaving a kids profile, or entering a profile with a passcode, shows the PasscodePad **on the TV** and answers "waiting for the passcode on the TV" |
| `tv_say` | Act | Shows a message on the TV as a glass pop-up over any app (the Reminders window), with an optional chime and `Spoken.say`. Examples: "Dinner's ready", "Bedtime in 10 minutes". At most 140 characters, plain text, signed "From Claude · Robin's MacBook". Kept in Notifications |
| `tv_notifications` | Read / Act | The Notifications inbox (reminders, doorbell, updates, battery, Claude): list and mark read |
| `tv_screen_time` | Read | Today's and this week's time per app and per profile (`ScreenTime`), plus the Kids Daily Limit and how much is left. Reading only: limits are Never |
| `tv_recents` | Read / Act | The profile's recent apps (`WatchLog`); opens the Recent Apps deck; closes a card only where `HomeMode.mayForceStop` allows (Careful) |
| `tv_screensaver` | Act | Starts the screensaver now, previews a look (Nature Clock, Sleepy Welly, Aerials, My Photos, Lyrics…), goes to the next look. Which look is the default stays in the catalog |
| `tv_sounds` | Act | Control Center's Sounds (rain, fireplace, ocean, brown noise): play, stop, volume |
| `tv_photos` | Read / Act | My Photos: count, the newest, which ones the Photo Frame and screensaver use; refresh Immich now; remove one of Claude's own photos. Sending photos is a Mac-side tool (§4.3c) |
| `tv_lyrics` | Read / Act | Opens Lyrics for what's playing; reads the current line and the song's source (NetEase, LRCLIB) |
| `tv_control_center` | Act | Opens Control Center or the Quick Panel on the TV, so the person sees the tiles. Every tile's action already has its own tool |
| `tv_lock` | Act | Shows the lock screen and profile picker (`LockView`), as leaving the TV for the night does |
| `tv_welly` | Read / Act | Welly's memory for the current profile: list facts, forget one (Act), add one (today's `remember`). Asking Welly a question stays out: Claude is already the brain here |
| `tv_capabilities` | Read | Why a row is Unavailable: `Capabilities.missing` for every need (TV's ADB allowed, Now Playing access, usage access, Bluetooth, microphone, TMDB key present, Immich, Trakt signed in, Home Assistant, Kasa). Present or absent only, never a value |
| `tv_updates` | Read / Careful | Version, What's New, update check; "install" starts the release download, and Android's installer still asks on the TV |
| `tv_diagnose` | Read (developer) | One report: crashes the Watchdog counted, the last `ModeJob`, Keep Debugging, TCL's `TclAppBoot` app-op, TGuard kills seen in the log, free storage, Performance mode, missing capabilities. What the `diagnose` prompt calls |

**Folders, remote buttons, hidden apps and the rest of Settings** need no extra tools:
- folders, renaming and hiding apps from All Apps go through `tv_dock`;
- Remote Buttons gets catalog keys (`remote.netflix`, `remote.tcl_settings`…), as do Music Glow, Holiday Look, Clock Scenes' colour, widgets, Your Cards' switch, At Power-On, Text Size, Reduce Motion, Language, Tips, Sounds and every other row.

### 4.3c Mac-side tools (run by the bridge on the Mac, reusing the tools/ scripts)

Some things start on the Mac, not the TV: a photo in Finder, a Netflix history file. The bridge offers these
tools itself, by calling the scripts that already do them, so Claude never re-implements them:

| Tool | Tier | Uses | What it does |
|---|---|---|---|
| `tv_send_photos` | Act | `tools/photos.py` | Sends photos from paths on the Mac to My Photos |
| `tv_make_scene` | Act | `tools/scene.py` | Makes a Clock Scene from a photo (depth model on the Mac) and sends it |
| `tv_set_cards` | Act | `tools/card.py` | Writes Your Cards from a list (title, value, subtitle, picture), checked against the same limits |
| `tv_import_history` | Act | `tools/import_history.py` | Imports a Netflix or YouTube history file for a profile (the summary only, as today) |
| `tv_check_tv` | Read | `tools/check_tv.py` | The read-only SAFE / LIMITS / UNSAFE report for any TV address |

These read only the paths named in the call. Keys never go this way: `send_key.py` still asks in the person's own
terminal, and the bridge refuses any tool call that names a `Secrets` key.

### 4.3d Built to be the best MCP server, not just a working one

- **Server instructions.** A short `instructions` text for the model:
  - find before set;
  - show the person (`tv_show_setting`) when they ask "where";
  - never ask for keys or passcodes;
  - say what changed and offer Undo;
  - picture, sound, network and account settings are only opened, never changed.
- **Errors that teach.** Every refusal says why and what to do:
  - an unknown key suggests the three closest keys ("Did you mean `appearance.clock_colour`?");
  - a Never row names the reason;
  - Unavailable says what's missing (from `tv_capabilities`);
  - a busy TV says "try again in 2 s".
- **Batches with one Undo.** `tv_set_setting` takes `changes: [{key, value}…]` (up to 10), applied in order. If one fails, the earlier ones are put back. Shown as one toast, "Claude changed 4 settings · Undo". So "make the TV cosy for tonight" is one call.
- **Dry runs.** `preview: true` on `tv_set_setting`, `tv_dock` and `tv_profiles` says what would change without changing it. That's how Claude answers "what would happen if…".
- **Argument completion.** `completion/complete` for setting keys, app names, profile names, wallpaper ids and screensaver looks, so Claude Code's prompts and the card complete them.
- **Resource templates.** `mahittv://setting/{key}`, `mahittv://app/{package}` and `mahittv://profile/{id}`, each @-mentionable in Claude Code.
- **Per-profile honesty.** Settings that belong to a profile (theme, wallpaper, clock colour, Dock, My List) say which profile they changed, and take an optional `profile` (Act; a protected profile asks for its passcode on the TV).
- **Two levels of detail.** Read tools take `detail: "short" | "full"` and default to short, so a status check stays under about 300 tokens and the screenshot only comes when asked.
- **Tool sets.** Like Home Assistant's server, each computer chooses what it sees:
  - **Everyday** (default): settings, status, media, apps, profiles, say, info;
  - **Home**: lights, scenes, Home Assistant, Sounds;
  - **Developer**: screen pictures, keys, logs, perf, diagnose;
  - **Mac**: the §4.3c tools.

  That's about 15 tools for a living-room Claude, and all about 40 for development. Claude Code's tool search loads them only when needed either way.
- **Several TVs.** Each paired TV is its own server entry (`mahittv`, `mahittv-bedroom`), named from the TV's About This TV name. `tv_move_to_tv` already hands playback between them.
- **Confirmations through the client.** Careful tools ask through MCP elicitation (`input_required`) where the client supports it ("Turn the screen off?"). Elsewhere `destructiveHint` makes Claude ask. Either way, the TV refuses a Careful call that comes without `confirmed: true`.
- **Untrusted text is marked.** Titles, app names, notifications and log lines come back in a `tv_text` field, so the model knows they are data, not instructions.

### 4.3e Coverage map: every part of Welly and how Claude reaches it

| Part of the app | Tool(s) | Left out on purpose |
|---|---|---|
| Settings (7 sections, 15 pages, ~145 rows) | `tv_find/get/set/show_setting`, `tv_undo` | Never rows (D6) |
| TV tab, Clock Scenes, widgets, Your Cards | catalog keys, `tv_wallpaper`, `tv_set_cards` | — |
| Dock, folders, move mode, All Apps, hidden apps | `tv_dock`, `tv_apps`, `tv_open` | Uninstalling |
| Top Shelf picks, For You, trailers, SmartTube | `tv_info kind=picks`, `tv_open_title`, `tv_youtube` | — |
| Continue Watching, Up Next, My List, Watch Next | `tv_continue_watching` (incl. hide), `tv_my_list` | — |
| Search, InSight, Catch Me Up, Family Pick, recap | `tv_search_titles`, `tv_info` | — |
| Now Playing, media keys, Lyrics, Music Glow | `tv_media`, `tv_lyrics`, catalog | — |
| Volume, brightness, mute, sleep timer, screen off | `tv_volume`, `tv_brightness`, `tv_sleep_timer`, `tv_screen_off` | The TV's own sound and picture settings |
| Control Center, Quick Panel, dynamic dot | `tv_control_center`, `tv_status` | — |
| Inputs, Live TV, TV guide, Apple guide | `tv_open` | — |
| Profiles, characters, kids mode, App Lock | `tv_profiles` (switching), read-only lists | Passcodes, Allowed Apps, App Lock changes, Daily Limit |
| Screen Time, Recent Apps | `tv_screen_time`, `tv_recents` | — |
| Welly (memory, reminders) | `tv_welly`, `tv_reminder` | Asking Welly (Claude is the brain) |
| Home tab: lights, scenes, Home Assistant, doorbell | `tv_lights`, `tv_scene`, `tv_home`, `tv_notifications` | Locks and alarms (as today) |
| Sounds, AirPods, Listen Alone | `tv_sounds`, `tv_status` | Bluetooth pairing |
| Screensaver and its looks | `tv_screensaver`, catalog | — |
| My Photos, Immich, Photo Frame | `tv_photos`, `tv_send_photos` | Immich key |
| Notifications, reminders, low battery, What's New, Tips | `tv_notifications`, `tv_updates`, catalog | — |
| Move to another TV, Phone Remote, DuoRemote | `tv_move_to_tv`; the same endpoint serves them later | Turning Phone Remote off from Claude (it would cut the link): Careful, with a warning |
| Updates, Performance, Keep Debugging, Watchdog | `tv_updates`, `tv_perf`, `tv_diagnose` | — |
| Original mode, Clean Up This TV (debloat), the switch | read-only state in `tv_diagnose` | Switching, turning apps off (CLAUDE.md "Always") |
| Keys and secrets (TMDB, Watchmode, Immich, HA, iCal, TomTom, Trakt) | present or absent in `tv_capabilities` | Values, ever |
| Remote Buttons | catalog keys `remote.*` | — |
| Lock screen, welcome, intro | `tv_lock` | — |

### 4.4 App-only tools (for the card, hidden from the model)

`tv_ui_frame` (a small JPEG and the status), `tv_ui_press`, `tv_ui_volume`, `tv_ui_find`.

### 4.5 Resources and prompts

**Resources:**
- `mahittv://settings` (the whole catalog as JSON);
- `mahittv://status`, `mahittv://apps`, `mahittv://screen.jpg`, `mahittv://log`;
- `ui://mahittv/remote` (the card).

**Prompts** (shown in Claude Code as `/mahittv:…`):
- `movie-night` (lights, Do Not Disturb, Family Pick);
- `tidy-dock` (suggest a Dock from Screen Time);
- `diagnose` (status, screen, logs and perf in one report);
- `bedtime`;
- `whats-new` (this version's What's New).

---

## 5. Pairing and the Connect Claude page (Android)

**Where:** Settings › System › **Connect Claude** (a new page, `P_CLAUDE`).

**What the page has:**
- An **Allow Claude** switch (off by default).
- **Pair a Computer** shows a 6-digit code, big, for 2 minutes.
- **Computers:** each with its name, "Full access" or "Read only", last used, and **Forget**.
- **Developer Tools** (off by default) unlocks `tv_screen` pictures, `tv_press`, `tv_type`, `tv_logs` and `tv_perf`.
- **Activity:** the last 100 actions, for example "Robin's MacBook · set Clock Colour to White · 9:41 PM".

**Pairing flow:**
1. On the Mac: `python3 tools/tv_mcp.py pair`.
2. The bridge finds TVs with a UDP broadcast on the home network. `_mahittv` answers with its name and port. This is stdlib, as PR 100 already does for Kasa; mDNS would need a library.
3. The bridge sends `POST /mcp/pair {computer: "<hostname>"}`. The TV shows a sheet: "Pair Robin's MacBook with Claude? Code 482 913".
4. The person types the code in the terminal. Three wrong codes close it.
5. The TV answers with a 256-bit token and its hardware address. The bridge stores both in the macOS Keychain (`security add-generic-password -s mahittv-<tv id>`). Nothing is printed.
6. The bridge prints the one command to add it:
   - Claude Code: `claude mcp add mahittv -- python3 /path/tv_mcp.py`
   - Claude Desktop: the `.mcpb` bundle (§7.3)

**On the TV:**
- Tokens are kept hashed (SHA-256) in `files/claude-computers.json`, never in Prefs or logs.
- Every request needs **all four** of these, or it gets 401/403 with no detail:
  1. a private source address;
  2. no `Origin` header, or one on the TV's own address;
  3. a known token;
  4. Allow Claude on.
- Limits: 2 requests at once (as today), 30 calls a minute per computer, bodies up to 64 KB.

**When the TV's address changes:** the bridge broadcasts again and finds it by hardware address.

**Where it runs:** `:home`, beside `ToolServer`. Phase 0 checks whether `:home` survives with Netflix in front on the
TCL (TGuard, low memory). If it doesn't, the endpoint moves to `:keys` (always alive in Welly mode) and asks `:home`
for what needs it.

---

## 6. Making it look amazing

### 6.1 On the TV: the Claude activity

A new dynamic-dot activity (DESIGN-DYNAMIC-DOT.md `lives`, after the sleep timer):
- a white `sparkles` symbol; opened, it reads "Claude · Robin's MacBook" and the last action ("Set Clock Colour");
- its one control is **Pause**;
- it comes with the first call and leaves 60 s after the last, on the dot's own springs.

### 6.2 On the TV: toasts with Undo

Each Act or Careful change shows the home screen's glass toast (Wave C `Pill`): "Claude set Clock Colour to White ·
Undo". Over another app it shows in the key service's overlay, as Reminders' pop-up does. Several changes within 3 s
are grouped: "Claude changed 3 settings · Undo".

### 6.3 On the TV: the Settings beacon

`tv_show_setting` opens Settings and springs the list to the row (SNAPPY_FOCUS). The row's white platter then breathes
twice, a soft white rim growing 0→6 px and fading over 1.2 s (`Spring` presets, off under Reduce Motion). The emblem
on the left changes to the row's section. Spoken through `Spoken.say` for TalkBack.

### 6.4 In Claude Desktop: the TV Remote card (MCP Apps)

The card is `ui://mahittv/remote`, one HTML file in `app/assets/mcp/remote.html` with no build step and no network.
It uses Claude's own CSS variables (light and dark) and 44 pt targets.

**What it shows:**
- **Mirror:** the TV's picture, polled through `tv_ui_frame` every 1.5 s while the card is visible, paused when hidden. It shows the Welly screen; DRM video shows a "Protected video" plate.
- **Now Playing:** art, title and app, with play/pause.
- **D-pad** (↑ ↓ ← → OK), Back, Home, Menu, and a volume slider.
- **Find a setting:** a search box that lists `tv_find_setting` matches, with "Show on TV".
- Fullscreen and picture-in-picture where the host offers them (`ui/request-display-mode`).

Linked to `tv_status` and `tv_screen`, so the card appears whenever Claude looks at the TV. Claude Code shows the same
results as text and the screenshot as an image.

### 6.5 Icons

Server and tool icons as 64 px PNG `data:` URIs under 10 KB (Claude rejects SVG): the Welly mark, plus a symbol
per family (gear, remote, play, bulb).

---

## 7. Phases, each with its steps

Each phase is one PR (Phase 3 two), merged after `tools/check.sh`.

### Phase 0: Check and fix what's there (1 PR)

1. Check today's bridge with current Claude Code (2.1.292+). If it shows zero tools, make `tv_mcp.py` dual-era now: answer `server/discover`, accept `_meta` requests, add `resultType`. This is a 1-hour fix that makes the existing link work again.
2. `ToolServer`: check `Origin` (403 if foreign), and accept the secret in an `Authorization` header as well as the path. The path form is kept for DuoRemote until it moves.
3. TCL measurements (read-only):
   - With Netflix in front for 10 minutes, does `:home`'s socket still answer?
   - How long does `screencap` take?
   - Does `input keyevent` reach other apps over the TV's ADB? (It skips the key filter, which is fine here.)
4. Count `SettingsView` instance state in `rowName`/`rowState`/`enumChoices`/`enumNow`. I found 11 references to focus, section or profile in that range, so extraction looks feasible. Decide whether it is a move, or a move plus a small `Ctx` argument.
5. **Done when:** today's 33 tools list and run from Claude Code 2.1.29x, and the three TCL answers are written in this file.

### Phase 1: The MCP core on the TV (1 PR)

1. `Mcp.java`: JSON-RPC 2.0 over `POST /mcp` on ToolServer's socket. Implements:
   - `server/discover`, `tools/list`, `tools/call`, `resources/list`, `resources/read`, `prompts/list`, `prompts/get`;
   - legacy `initialize`/`ping`;
   - `resultType`, `ttlMs`, deterministic order, and the `MCP-Protocol-Version`/`Mcp-Method`/`Mcp-Name` headers.

   It uses the same `org.json` as today, with no libraries.
2. A tool registry: `McpTool {name, title, description, inputSchema, outputSchema, annotations, tier, icon, run}`. `WellyTools` entries are wrapped, not rewritten: one table maps each Welly tool to its `tv_` name, title and tier.
3. Results carry `structuredContent`, the same JSON as text, and `isError` for errors the model can act on. Errors use the Wave B wording (`Ui.why`), never `getMessage()`.
4. `tv_mcp.py` becomes the pipe: stdin → `POST /mcp` with the token, the answer → stdout, rediscovery on a connection error, and `--check`.
5. Tests:
   - `tools/McpTest.java`: JSON-RPC errors, both protocol eras, tier enforcement, deterministic order, an `outputSchema` check for every tool.
   - `tools/test_tv_mcp.py`: the pipe against a fake TV.
6. **Done when:** Claude Code lists the Everyday tools with titles and icons, read tools need no confirmation, and Careful tools ask.

### Phase 2: Pairing, Connect Claude, the activity and Pause (1 PR)

1. `ClaudeLink.java`:
   - pairing codes (6 digits, 2 minutes, 3 tries);
   - tokens (`SecureRandom` 32 bytes, stored hashed in `files/claude-computers.json`);
   - per-computer access, last used, and the activity log (`files/claude-activity.jsonl`, the last 100);
   - the paused-until time.
2. The UDP discovery answer on the TV (a small socket in the same process, only while Allow Claude is on, private senders only).
3. The Settings page `P_CLAUDE`: rows as in §5, the pairing `Sheet`, Forget behind the manager passcode, and the activity list as a sub-page.
4. The dynamic-dot activity (§6.1) and Pause.
5. The bridge's `pair` and Keychain code (stdlib `subprocess` calling `security`), and the `forget` command.
6. Translations: new strings in every catalogue (local script, no API).
7. **Done when:** a fresh Mac pairs with a code, the token never shows anywhere, read-only computers get refused writes, Pause stops all calls, and Forget cuts the computer off immediately.

### Phase 3a: The Settings catalog (1 PR, the biggest)

1. Move `rowName`, `rowState`, `enumChoices` and `enumNow` into `SettingsRows` (static, with a `Context` and a small view of the profile). `SettingsView` calls them, so the screen looks and behaves exactly the same. Screenshots before and after every page, and the existing tests.
2. Stable keys: `SettingsRows.key(id)`, e.g. `appearance.clock_colour`, `appearance.screensaver.look`, `location.city`, `system.performance`. Each key also has: its path (sections and pages from `pageParent`), its kind, whether it's protected (`PIN_MANAGER` rows), and its `need` (`SettingsActivity.need`, `Capabilities.missing`).
3. `SettingsRows.apply(ctx, key, value)`: the non-UI half of `pickEnum` and `activateRow` for toggles, choices and numbers, side effects included. Rows that open a picker or editor (Wallpaper, City, keys, Dock) get their own tools (`tv_wallpaper`, `tv_dock`) or `tv_show_setting`. Text rows that need typing (City) take a value only where Settings would accept one; City checks `zones.json`.
4. The tier table per key (Never rows listed by key, D6).
5. `tools/SettingsCatalogTest.java`:
   - every row Settings can show has a key;
   - keys are unique and stable (a golden list, so a rename is deliberate);
   - every choice in the catalog is accepted by `apply`;
   - Never rows are refused.
6. **Done when:** `tv_find_setting("widgets")` → `appearance.widgets.show` in one call, `tv_set_setting` changes it with the same effect as the remote, and nothing on screen changed.

### Phase 3b: Find, show, undo and Welly (1 PR)

1. `tv_find_setting` scoring and `settings-synonyms.json`. A golden test of 40 phrases → the expected keys, in English and two other languages.
2. `tv_show_setting`: an `EXTRA_SETTING_KEY` intent → `openSection` → the beacon (§6.3).
3. `tv_undo` and the toast with Undo (§6.2), grouped within 3 s. Over other apps, through the key service's window.
4. Welly gets `find_setting`/`set_setting`/`show_setting` under the same tiers, and its prompt learns them.
5. **Done when:** "Claude, make the clock white" → one find and one set → the toast with Undo on the TV, and Undo puts it back. "Welly, where's the screensaver setting?" flies Settings there.

### Phase 4: Agent tools that replace adb (1 PR)

1. `tv_screen`'s structure:
   - `HomeView.describe()`: tab, focus label and kind, open overlay or sheet, the rows on screen;
   - `SettingsView.describe()`: page, focused row, its value;
   - otherwise the front package from `dumpsys activity` through the ADB.

   It is built on the UI thread with a 500 ms timeout, and is never part of `onDraw`.
2. `tv_screen picture:true` through `PhoneRemote.frame`. A cross-process call to `:keys`, since its ADB connection lives there, or a second `Adb` in `:home` if Phase 0 shows that's cheaper.
3. `tv_press` and `tv_type`: `input keyevent` and `input text` through the ADB, or straight into Welly's window when it's in front (no ADB round trip). The 20-key limit and a 50 ms gap between keys. Returns the new `tv_screen`.
4. `tv_apps`, `tv_open`/`tv_close` (the existing `launch_app`/`close_app`/`input`, plus Welly's own screens), and `tv_dock`, reusing `AppLayout` and the move-menu code.
5. `tv_logs` (`logcat -d -v time -s Welly -t N` through the ADB, plus the secret filter) and `tv_perf`.
6. All of these sit behind **Developer Tools**.
7. **Done when:** "Claude, check the Settings page looks right" → `tv_show_setting` and `tv_screen picture` → the screenshot, with no adb on the Mac. "Why did the weather fail?" → `tv_logs` finds the line.

### Phase 4b: The rest of the app (1 PR)

1. The §4.3b tools, each wrapping code that already exists:
   - `ProfileManager` (profiles, with the passcode on the TV);
   - the Reminders window (`tv_say`), `Inbox`, `ScreenTime`, `WatchLog` and `RecentsOverlay`;
   - `DreamView` (`nextLook`/`LOOKS`) and `Soundscape`;
   - `Photos` and `ImmichPhotos`, `LyricsSource`;
   - `HomeView` (Control Center, Quick Panel), `LockView`, `WellyMemory`;
   - `Capabilities`, `Updates` and `WhatsNew`, plus `Watchdog`/`ModeJob` state for `tv_diagnose`.
2. Remote Buttons rows in the catalog (`Prefs.keyApp`, for this TV's brand only, as the Remote Buttons screen shows).
3. The bridge's Mac-side tools (§4.3c), each a `subprocess` call to the existing script, with paths checked and no key names allowed.
4. Tool sets (§4.3d) per computer on the Connect Claude page, with Everyday as the default.
5. A coverage test, `tools/McpCoverageTest.java`, that fails if any of these lacks a tool, a catalog key or a written reason to stay out (`assets/mcp/coverage.txt`):
   - a `HomeApps` tile (`INPUTS`, `SLEEP`, `LOCK`, `RECENTS`, `POWER`, `BRIGHTNESS`, `FOLDER`, `APPLE_GUIDE`, `LYRICS`, `MEDIA`, `SOUNDS`, `LISTEN_ALONE`, `HOME_ASSISTANT`, `SEARCH`, `INBOX`, `FOR_YOU`);
   - a `WellyTools` case;
   - a Settings row.

   So a new feature can't quietly miss the MCP.
6. **Done when:** "Tell everyone dinner's ready" pops up on the TV over Netflix. "How long did the kids watch YouTube today?" answers from Screen Time. "Put rain sounds on" plays. "Make a Clock Scene from this photo" sends one. The coverage test passes.

### Phase 5: The TV Remote card and the Desktop bundle (1 PR)

1. `app/assets/mcp/remote.html`: postMessage by hand (`ui/initialize`, `tools/call`, `ui/notifications/size-changed`), Claude's CSS variables, light and dark, the layout in §6.4. About 25 KB, no libraries.
2. The `ui://mahittv/remote` resource, `_meta.ui` on `tv_status`/`tv_screen`, and the app-only tools `tv_ui_*` (`visibility: ["app"]`).
3. Icons (§6.5), generated once with a small script into `app/assets/mcp/icons/`.
4. `tools/mahittv.mcpb`: manifest (the `python` type, stdlib only), the bridge and a README. Pairing still goes through `tv_mcp.py pair` in a terminal, or a first-run `pair` tool (Read tier) that shows the code prompt through form elicitation.
5. **Done when:** in Claude Desktop, "show me the TV" draws the card, the d-pad moves the focus on the TV, and the mirror updates.

### Phase 6: Resources, prompts and live updates (1 PR)

1. The resources in §4.5, with `ttlMs`; `mahittv://settings` is regenerated when Prefs change.
2. The prompts in §4.5, written as MCP prompt templates. Each one names the tools it uses.
3. `subscriptions/listen` for now playing and the focused screen, which the card can use instead of polling where the host supports it. Polling stays as the fallback.
4. **Done when:** `/mahittv:diagnose` in Claude Code makes one report with status, screen, the last 50 log lines and perf.

### Phase 7: Docs, tests on the TCL and polish (1 PR)

1. README "Claude on your TV": what it is, pairing, what it can and can't do, and how to forget a computer.
2. CLAUDE.md notes (Mcp, ClaudeLink, SettingsRows, tiers, the never list), and an update to `tv_mcp.py`'s header.
3. `tools/mcp_smoke.py`: read-only calls against the real TV (discover, list, status, find, screen).
3b. **Evals** (Anthropic's advice for tools: measure, don't guess), in `tools/mcp_evals/`:
   - **The tasks:** 60 everyday asks, each with what must be true at the end. Examples: "make the clock white", "where's the screensaver setting", "why is Up Next unavailable", "put the bedroom lights at 20 % and start Netflix", "dock YouTube first", "what did I change today", "undo that".
   - **How they run:** `claude -p` with the server against a fake TV (the McpTest fixture), which checks the end state.
   - **What's recorded:** pass rate, tool calls per task and tokens.
   - **The goal:** 95 % pass, and two calls or fewer for every single-setting change.
   - **What they're for:** finding descriptions and synonyms that mislead. Rerun them after every tool change.
4. The TCL checklist (§9) done, with results written here.
5. **Done when:** a fresh pairing on the TCL, the checklist all green, and the memory and TODO updated.

---

## 8. The `tv_find_setting` answer, concretely

```json
{"matches": [
  {"key": "appearance.clock_colour", "title": "Clock Colour",
   "path": "Settings › Appearance & Startup › Clock Colour", "kind": "choice",
   "value": "photo", "value_title": "Matches the Photo",
   "choices": [["photo","Matches the Photo"],["white","White"],["black","Black"],["glass","Frosted Glass"]],
   "available": true, "protected": false}
], "more": 0}
```

`tv_set_setting {"key":"appearance.clock_colour","value":"white"}` answers:

```json
{"key": "appearance.clock_colour", "was": "photo", "now": "white", "undo": "u-7f3a", "shown_on_tv": true}
```

The TV toasts "Claude set Clock Colour to White · Undo".

---

## 9. Checks on the TCL (Phase 7)

1. Pair from the Mac. The code shows on the TV, and the token never appears in the terminal, `~/.claude.json` or `adb logcat`.
2. With Netflix playing for 10 minutes, `tv_status` still answers. `tv_screen picture` shows Netflix's UI, or black for DRM video.
3. `tv_find_setting` for 10 phrases gives the right first match.
4. `tv_set_setting` on a toggle, a choice and a screensaver look: the toast and Undo show, and the change survives a restart of `:home`.
5. Never rows are refused (App Lock, Reset, Picture), and a manager-passcode row says so.
6. Pause from the dot works; Forget works.
7. The card in Claude Desktop: the mirror updates and the d-pad works.
8. The dot, the toast and the beacon look right in daylight and at night, and with Reduce Motion.

Results on the TCL, 2026-12-15 evening (as Guest, Welly 2.0.2 own build):

1. Done (paired 2026-12-14). The token isn't in `~/.claude.json` (searched for the token itself), and the TV's log has no 64-hex string at all.
2. With Netflix in front, `tv_status` answers (`playing_app` is the last media session, Spotify, not the app in front).
   `tv_screen` is a Developer Tools tool, so this Full Access computer doesn't have it; adb's screencap of Netflix comes back
   empty (the app blocks screenshots). The 10 minutes of playback is still to do with the owner.
3. 10 of 10 after one fix: "screensaver" found the Scene row first; a page's own name now gives its first row (Type).
4. A switch (Moon Phase) and a screensaver look (Sleepy Welly) changed and stayed after `:home` restarted (an install).
   A choice (24-hour clock) is the manager's: refused for Guest, as it should be. The toast had no Undo: it now says
   "Claude changed Moon Phase. Press OK to undo.", and OK on the TV put it back.
5. Reset, Restore Original TV, Passcode, App Lock, Allow Claude and Home Screen are all "only at the TV" and refused.
6. Pause from the dot: OK on the capsule pauses (calls get "paused until 8:38 PM", the time was missing before) and OK
   again resumes. Forget wasn't tried: it would unpair this Mac, and pairing again needs the manager on the TV.
7. Not done: needs Claude Desktop open with the card.
8. At night only: dot, capsule and toast look right. Daylight and Reduce Motion are left.
Also found: `tv_open` of Welly started the microphone (and asked for it); now it only shows the tab.

---

## 10. Risks and what I'd do about them

| Risk | Plan |
|---|---|
| `:home` killed while an app is in front (TGuard, low RAM on 2.45 GB) | Phase 0 measures it. If it's killed, the endpoint moves to `:keys` and wakes `:home` only for what needs it |
| Extracting `SettingsRows` changes how Settings behaves | Move code without rewriting it, and check screenshots of every page before and after |
| Protocol churn (2026-07-28 is new; Claude Code had "zero tools" reports) | Dual-era endpoint, `--check` in the bridge, and tests for both eras |
| Prompt injection through on-screen text (titles, app names in `tv_screen`) | Results mark them as TV text; tiers are enforced on the TV, so injected text can't reach Never rows; Careful tools ask first |
| Someone on the home Wi-Fi tries the port | Tokens per computer, private addresses only, Origin check, rate limit, Allow Claude off by default |
| `screencap` is slow (1–2 s) | One capture at a time (`PhoneRemote.frame` already shares the last frame), 1.5 s polling, and polling paused when the card isn't visible |
| Too many tools for Claude's context | Tool sets (about 15 tools by default), search instead of list, short answers by default, and the card's tools hidden from the model |
| An agent flips many settings fast | 30 calls a minute, grouped Undo, and Pause on the dot |

---

## 11. What's left out, and why

- **claude.ai and the phones:** they would need a cloud relay that opens the TV to the internet. Off by the house rules.
- **LG and Samsung:** no listening socket from a web app. A possible later phase through webOS's JS service.
- **Changing the TV's own picture, sound, network or account settings:** CLAUDE.md "Always". Only `tv_show_setting`-style opening of those pages, as Welly's `settings` tool does today.
- **Installing APKs over MCP:** adb from the Mac stays the only way. An agent that can install apps on the TV is too much power for a home link.
- **Reading keys and secrets:** `Secrets` answers present or absent only, and MCP never returns either.
- **Hands-free "Hey Claude" on the TV:** that's Welly's job (the Mic button).

---

## 12. Size

About 10 PRs:

| Phase | PRs | Size |
|---|---|---|
| 0 | 1 | Small |
| 1 | 1 | Medium |
| 2 | 1 | Medium |
| 3a + 3b | 2 | 3a is the large one |
| 4 | 1 | Medium |
| 4b | 1 | Medium |
| 5 | 1 | Medium |
| 6 | 1 | Small |
| 7 | 1 | Small, plus TV time |

Phases 0 and 3a decide the rest. If Phase 0 shows `:home` gets killed, Phase 1 moves to `:keys`. If 3a's extraction
turns out tangled, 3a ships `tv_show_setting` (navigate and beacon) first and set-by-key after.

---

## 13. Sources (checked 2026-12-14)

- Spec 2026-07-28: https://modelcontextprotocol.io/specification/latest/changelog · https://blog.modelcontextprotocol.io/posts/2026-07-28/
- Versioning and dual-era: https://modelcontextprotocol.io/specification/2026-07-28/basic/versioning
- Streamable HTTP: https://modelcontextprotocol.io/specification/2026-07-28/basic/transports/streamable-http
- Tools: https://modelcontextprotocol.io/specification/2026-07-28/server/tools
- Authorization: https://modelcontextprotocol.io/specification/2026-07-28/basic/authorization
- MCP Apps: https://blog.modelcontextprotocol.io/posts/2026-01-26-mcp-apps/ · https://github.com/modelcontextprotocol/ext-apps · https://modelcontextprotocol.io/extensions/client-matrix
- Claude's connector docs (elicitation, MCP Apps design, limits, .mcpb): https://claude.com/docs/connectors/building/index
- Claude Code MCP: https://code.claude.com/docs/en/mcp
- Writing tools for agents: https://www.anthropic.com/engineering/writing-tools-for-agents
- Security best practices: https://modelcontextprotocol.io/docs/tutorials/security/security_best_practices
- Prior art:
  - https://github.com/MiddlePoint-Solutions/mcp-on-android-tv
  - https://github.com/pigeek/androidtvmcp
  - https://www.home-assistant.io/integrations/mcp_server/
- The "zero tools" report is third-party and not confirmed here: https://mixed-news.com/en/claude-code-2-1-292-stdio-mcp-protocol-2026-07-28-docs-contradict/. Phase 0 step 1 checks it.
