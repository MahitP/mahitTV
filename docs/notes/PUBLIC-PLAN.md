# The public build: a Home for everyone

The plan for making Welly right for a stranger's TV. Written 2026-12-16, reviewed twice (see "What the reviews changed"). The evidence behind it is in [PUBLIC-REPORT.md](PUBLIC-REPORT.md).

**Goal.** Someone with any TV, any home and no computer installs the APK and, in a few minutes with only the remote (and a phone for long text), has their own profiles, rooms, devices and services.

**Where it stands (2026-12-16).** Phases 1 to 8 are built and phase 10's tests and screens on a computer are done. Open: 9.3 to 9.8 (the owner's decisions and the release itself), and 10.4 and 10.5 (a real TV, real devices, a stranger). "Built as" notes say where the code differs from the first idea.

**What this plan doesn't do.** It publishes nothing: no release, version bump or store listing. TODO.md §12 still holds those, and they wait for the owner's yes.

## Rules for every step

1. **One build per audience.** `./build.sh` may include what's in the git-ignored `personal/` folder. `./build.sh --generic` never does, and a test proves it.
2. **The TV is enough.** Nothing a stranger needs may say "config.properties", "README" or "from a computer". Long text comes from a phone through a QR code.
3. **Say the truth.** A device that can't be controlled says why and what to do. Nothing pretends to be a light.
4. **At home means at home.** Device traffic goes only to private IPv4 addresses: no redirects, no cloud account, no Welly server.
5. **Plain Java 8, no libraries, API 26+.** 60 fps on a 2 GB TV: nothing is allocated in `onDraw`, no network on the main thread.
6. **Every new line of text** goes through `Ui.tr` and all 28 catalogues, right to left included.
7. **Each phase ends green**: `./build.sh`, `./build.sh --generic` and `tools/check.sh`.

## The design

### Home tab

Today it is one fixed floor plan with four fixed lights. The public Home is built from what the person has.

```
   TV   [Home]   Welly                                          9:41

   Home                                       3 lights on  ·  1 not responding
   ┌──────────────┐ ┌──────────────┐ ┌──────────────┐ ┌──────────────┐
   │ (o) Ceiling  │ │ ( ) Lamp     │ │ ( ) TV Plug  │ │  +  Add      │
   │     80%      │ │     Off      │ │     On       │ │     Accessory│
   └──────────────┘ └──────────────┘ └──────────────┘ └──────────────┘
   Living Room                                             (a header per room)
```

- **Sections**: one per room, in the order made; accessories without a room come last. The last tile is always Add Accessory.
- **Tile**: icon in a circle, name, state. Lit: white tile, ink text, amber icon. Off: smoked glass, white text. Not responding: dimmed, with the words (never colour alone).
- **OK** switches it at once and puts it back, with the reason, if the device doesn't answer. **Hold OK** opens its sheet: brightness, Rename, Room, Remove.
- **Empty**: one icon, one sentence, one focused button: Add Accessory.
- No scene bar, no weather effects (TODO §0).

### Add Accessory

One sheet. It never asks for a brand first, because the person shouldn't need to know what "WiZ" is.

1. **Looking**: the search starts by itself. Found things arrive as rows, each with its maker. Already added ones aren't offered.
2. **Connect**: only for what needs it. Hue: a picture of the bridge, "Press the round button on your Hue Bridge", a 60 s ring; it continues by itself when pressed. Home Assistant: a QR code, the phone signs in on Home Assistant's own page.
3. **Which room?**: suggested rooms plus the ones made; a bridge keeps its own room names.
4. **Done**: a tick, the name, and the light blinks once so the person sees which one it was. Then back to looking.

Nothing found after 10 s: "Make sure it's on and on the same Wi-Fi", with Search Again and Enter an Address.

### How it fits the code

`SmartHome.Bridge` stays the only door. A fixture id is `room.device` (`r1.d3`), as it already is, so Welly's tools, the phone remote and Claude's tools keep working. `SmartHome` becomes the one place that knows rooms and names; today four files each read `house.json`.

| New file | Does |
|---|---|
| `HomeStore` | `home.json` in the app's private files: rooms, accessories, bridges. Pure parse and write. |
| `Lan` | One HTTP request over a socket to a private IPv4 address (TLS with a pinned certificate for Hue), one UDP ask-and-collect. |
| `HomeDrivers` | Kasa, Hue, LIFX, WiZ, WLED, Shelly, Home Assistant: find, read, set. |
| `HomeBridge` | `SmartHome.Bridge` over the store and drivers. |
| `AccessoryGrid` | The Home tab. |
| `HomeFinder` | The search: broadcasts, mDNS and one typed address. |
| `HaSignIn` | Home Assistant's sign-in on the phone, and its tokens. |
| `AccessorySheet` | The Add Accessory sheet and an accessory's sheet (a window over the home screen, so setup can open it too). |

## Phase 1: Separate the personal layer

1. Move `app/assets/house.json` and `tools/make_house.py` to `personal/`, add `personal/` to `.gitignore`, and keep a copy where the owner builds.
2. `build.sh`: copy `personal/assets/*` into the assets only without `--generic`. Built as: the web app dropped the 3D house for everyone, since it never controlled a light there.
3. `HomeView`: the floor plan when `house.json` is packed, else `AccessoryGrid`. Both extend one small `HomeTab` class.
4. Replace fixed names: sample profiles, the sample weather prompt, the words for particular rooms.
5. `tools/test_public_build.py`: fails when a tracked file, or the generic APK, holds the floor plan, a family name or a private address. Run by `tools/check.sh`.

**Done when** the generic APK has no `house.json`, the normal build still shows the floor plan, and the test fails when a name is put back.

## Phase 2: The home's data and the drivers

1. `HomeStore` with a version number, atomic writes (temporary file, then rename), and a broken file kept aside instead of wiped.
2. `Lan.http`: private IPv4 only; 2 s to connect, 3 s to read, 512 KB at most; no redirects; chunked and plain bodies.
3. `Lan.https`: trusts the certificate seen while pairing, by its SHA-256, and refuses another one later.
4. Drivers, each with its packet builder and parser as pure functions:
   - **Kasa** (TCP 9999): plugs, bulbs, dimmers. Newer firmware that refuses: says so.
   - **Hue** (HTTPS, falling back to HTTP on old bridges): pair, lights, rooms, set.
   - **LIFX** (UDP 56700): label, power, brightness.
   - **WiZ** (UDP 38899): bulbs and sockets. Signed firmware (`-32602`/`-32605`): says it only listens to its own app (no setting for it was found in the makers' pages).
   - **WLED** and **Shelly** (HTTP): Gen1 and Gen2+. With a password: says so.
   - **Home Assistant**: lights and switches by its REST API.
5. An accessory that moved to another address is found again by its id, at most once a minute.
6. `tools/HomeDriversTest.java` pretends to be each device and runs the real drivers against it (built as one Java file: no second program to start).

**Done when** find, read, set and "no answer" pass for every driver against the fakes.

## Phase 3: Finding things

1. In parallel: the broadcasts (Kasa, LIFX, WiZ) and mDNS (`_hue._tcp`, `_wled._tcp`, `_shelly._tcp`, `_http._tcp` for Shelly Gen1, `_home-assistant._tcp`).
2. A multicast lock while searching, released after; the search stops when the sheet closes.
3. One row per device, whatever answered twice.
4. Enter an Address: asks that address what it is (`/json/info`, `/shelly`, `/api/config`, Home Assistant's `/manifest.json`, then the UDP ones).
5. Nothing is contacted until the person opens Add Accessory.

**Done when** the pretend devices are found by address, and the broadcast answers are read right. A broadcast on a real network waits for 10.4.

## Phase 4: The Home tab

1. `AccessoryGrid`: 4 columns, 80 px safe area, sections, scroll that follows focus, header with the summary.
2. Focus: the white rim and 1.06 lift used elsewhere; springs from `Spring`; no motion with Reduce Motion.
3. Keys: arrows by position, ↑ from the top to the tab bar, OK, hold OK, Back.
4. States read when the tab opens and every 15 s while it shows; never in the background.
5. TalkBack: each tile says name, room, state.
6. The kids profile can switch what it may, and never sees Add or Remove.

**Done when** it shows 0, 1, 12 and 40 accessories correctly in English, German (long words) and Arabic.

## Phase 5: Add Accessory and an accessory's sheet

The steps in "Add Accessory" above, then:

1. Back goes one step back, and never leaves a half-added accessory.
2. Codes and keys are never shown, logged or put in a URL.
3. The same sheet opens from the Home tab, from Settings › Smart Home and from setup.
4. Remove asks first. Removing a bridge removes its accessories and says how many.
5. Settings › Smart Home lists rooms and accessories, and bridges with Forget.

**Done when** each path works with the remote only, and pulling the network out at each step gives a plain sentence and a way on.

## Phase 6: Everything that speaks of rooms

1. `SmartHome.names` and `SmartHome.rooms` replace the four readers of `house.json`.
2. Welly: the room in `set_lights` becomes the home's own rooms; "turn off the lights" with no room asks or does all; "my room" is the profile's chosen room.
3. Claude's tools and the phone remote: the same names.
4. Guests keep to the rooms the manager allows; the default is none but the living room, and none when there isn't one.

**Done when** `WellyWordsTest` passes with a home that has none of the old rooms.

## Phase 7: No computer needed

1. **Profiles on the TV**: Add, Rename, Remove, role and picture. The last manager can't be removed. Passcodes as today.
2. **Keys from the phone**: the one-time QR page takes a Gemini key, the calendar link, the TomTom key and addresses, not only TMDB and Watchmode. Each is checked, kept on the TV, never shown again.
3. **Channel buttons**: change channels by default; brightness is a choice. The owner's build keeps brightness.
4. **Setup** gains "Who uses this TV?" and "Your Home", both skippable.
5. Rewrite every sentence that names a README, a config key or a script.

**Done when** the scan in the report finds none of those words in what a generic build shows.

## Phase 8: LG and Samsung

1. The same Home grid, from the device's own storage, with WLED, Shelly and Hue's older API by plain HTTP, added by address (a web app can't search the network).
2. No lights that control nothing. The demo on the website says it's a demo.
3. Lights that need UDP or a pinned certificate: "Add these on a Google TV".

**Done when** the preview shows empty, full and not-responding homes, and the ES5 check passes.

## Phase 9: Ready to ship

1. **Privacy page**: what stays on the TV, what each service receives. Linked from the website and the README (`docs/privacy.html`). A link inside the TV app waits: a TV has no good browser.
2. **Credits**: TMDB's sentence and logo, Open-Meteo, GeoNames, fonts and icons, in About.
3. **Android developer verification**: the owner registers the package and key before the 2027 rollout.
4. **Not Google Play** for now: a launcher that uses an accessibility service for remote keys, updates itself and uses adb would likely fail review.
5. **Aerials**: the videos are Apple's; the owner chooses whether the public build offers them.
6. **Free tiers**: TMDB and Open-Meteo are free for non-commercial use only. Charging money or showing ads needs a licence from each.
7. Certificates: Samsung's author certificate ends 2027-01-01.
8. Then TODO.md §12, with the owner.

## Phase 10: Prove it

1. Unit tests for the store, drivers, grid navigation and words.
2. `tools/check.sh`, the generic APK inspected, the size compared.
3. Screens looked at in the browser preview.
4. On a TV: each of the seven makers with a real device, the 15 m "no reading glasses" look, 60 fps on the 2 GB TV, TalkBack, one right-to-left language.
5. A stranger sets it up while nobody helps. Anything they ask is a bug.

## What the reviews changed

**Second review** (a scan of every `Config` key, every sentence that mentions a computer or a key, and every reader of `house.json`). Added:

- Gemini key, calendar and commute from the phone (7.2). Welly's online brain couldn't be turned on at all in a public build.
- Profiles on the TV (7.1), since they only came from the build.
- Channel buttons (7.3).
- Guests' "living room only" rule, which meant nothing in another home (6.4).
- A lamp that blinks when it's added (two identical bulbs can't be told apart otherwise).
- WiZ's signed firmware and Hue's HTTPS with its own certificate (2.3, 2.4), both found in the makers' and clients' current sources.
- Broken or half-written `home.json` (2.1).

**Third review** (each phase against "could this fail for a stranger, and could I tell?"). Changed:

- Phase 1 moved first: nothing else can be checked until a build without the personal layer exists.
- Fakes before screens (2.6), so the protocols are proven without owning seven brands.
- Dropped: cameras, locks, garage doors (safety), colour wheels (a first version needs on, off and brightness), Matter pairing on the TV (needs Google's libraries or a certified stack; Home Assistant covers it), cloud accounts, automations.
- Phase 10.4 and 10.5 stay open: no real device or TV was used to write this.
