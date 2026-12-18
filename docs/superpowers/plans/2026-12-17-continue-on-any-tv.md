# Continue on any TV Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Apple-style Handoff between every TV with Welly in one home: Home opens with "Continue *Title* · from Living Room" focused, one OK plays it here and the other TV pauses with "Moved to … · Move back".

**Architecture:** Pure, tested pieces first (`Seal`, `Spake2`, `Offers`, `TvHome`), then the runtime: a small HTTP server in `:keys` (`Handoff`) that pairs TVs, keeps every profile's place and talks sealed JSON to the other TVs; `:home` reads the offers file and draws the spot; the web app gets the same crypto in ES5 and the receiving side.

**Tech Stack:** Java 8 / Android SDK only (`javax.crypto`, `java.math.BigInteger`, `MediaSessionManager`), ES5 JavaScript for `web/`, Node for web tests.

**Spec:** `docs/superpowers/specs/2026-12-17-continue-on-any-tv-design.md` (read it first; this plan only adds the decisions it leaves).

## Global Constraints

- Java 8 language level, minSdk 26, targetSdk 33, no libraries; `./build.sh` must end with `Built Welly.apk`.
- `web/` is ES5 only, no `const`/`let`/arrow/`class`/Promise/fetch (`tools/check.sh web` greps); no Web Crypto required (use it only if present).
- Network: plain sockets only to private IPv4 numbers (`MoveTv.privateIp`), never a name lookup, no redirects; answers from a non-private address are dropped.
- The home key, the pairing code and session keys are never logged, never in a URL, never in Prefs, never sent to Claude; only a message's kind is logged.
- Text on screen through `Ui.tr`/`Ui.trf` (web `tr`/`trf`), then `python3 tools/translate.py` and every catalogue filled; `--check` passes.
- A new Settings row gets a `Catalog` entry and its key in `tools/settings-keys.txt`; pairing and Forget are never rows.
- A new Welly tool gets its `WellyRules` line; a new MCP tool its line in `tools/mcp-coverage.txt`.
- Offer window 4 hours, finished at 95 %, take-timeout 1.5 s, banner 8 s, code 2 minutes and 3 tries, clock skew 2 minutes, heartbeat 30 s (spec values).
- Personal build only; commits without any Claude attribution lines; the finished work goes up as one PR after `tools/check.sh` passes, merged without asking (owner's rule for big features).

## Protocol (shared by Java and web; the tasks implement it)

- **Ports:** TCP 7084 (or the next 9 free) for HTTP; UDP 7083 for `welly-tv?` → `{"tv","name","port"}`.
- **HTTP:** `GET /handoff/hello` → `{"tv","name","port","paired":bool}`. `POST /handoff/pair/start|pair/1|pair/2`, `POST /handoff/msg`. Every answer carries `Access-Control-Allow-Origin: *`; `OPTIONS` is answered (the web app calls cross-origin; everything private is sealed). Body ≤ 64 KB, head ≤ 8 KB, 10 s read limit, 4 answering at once (as `PhoneRemote`).
- **Seal:** `box = 0x01 ‖ nonce(12) ‖ AES-256-GCM(key, nonce, plaintext, aad = "welly-handoff-1")` (128-bit tag), sent as lowercase hex. Plaintext is JSON with `"from"` (sender tv id) and `"at"` (ms). Refused: bad tag, `|now − at| > 120 000`, a nonce seen in the last 5 minutes.
- **Message kinds** (inside a sealed `/msg`; the answer is a sealed JSON or 204): `left_off {place}`, `places {}` → `{places:[…]}` (everything it holds, its own and relayed), `take {profile, family}` → `{place}` (pauses first; `null` if nothing), `moved {to, place}`, `gone {tv, profile, family, title}`, `play_here {place}` (the push), `members {members, home}` (after a join, a forget or a new key).
- **Place JSON:** `{tv, tvName, profile (trimmed, lower-cased name), role, pkg, app, family, title, link, pos, dur, playing, at, exact}`.
- **SPAKE2** (joiner J types the code, host H shows it), group RFC 3526 #14 (2048-bit MODP, g = 2), q = (p−1)/2:
  - `w = SHA-256("welly-pair-1" ‖ code) mod q`, code = the six arrows as `U D L R` letters.
  - `M = H2G("welly M")`, `N = H2G("welly N")`, `H2G(s) = (int(SHA-256(s‖0) ‖ … ‖ SHA-256(s‖7)) mod p)² mod p`.
  - J: `X = g^x · M^w`; H: `Y = g^y · N^w`; J: `K = (Y · N^−w)^x`; H: `K = (X · M^−w)^y`.
  - `TT = SHA-256(len‖idJ ‖ len‖idH ‖ len‖X ‖ len‖Y ‖ len‖K ‖ len‖w)` (4-byte big-endian lengths, unsigned big-endian numbers).
  - `kJ = HMAC(TT, "confirm J")`, `kH = HMAC(TT, "confirm H")`, `session = HMAC(TT, "session")`; each side proves itself with `HMAC(k, "ok")`.
  - Flow: `pair/start {tv,name}` → H shows the code (`:keys` popup), `{ok}`; `pair/1 {tv, X}` → `{Y, confirmH}`; `pair/2 {tv, confirmJ}` → H checks, answers `Seal(session, {home_key, home, members})`. A wrong `confirmJ` costs a try; after 3, or 2 minutes, the code is gone.

## Review Focus

- A TV's address changes (DHCP): it's found again by its id (UDP, or `hello` for web), never offered at a stale address forever. → Task 4 test `addressMovesById`.
- One TV's clock is off by minutes: messages are refused with reason `CLOCK`, and Settings › Other TVs says "This TV's clock is off" instead of failing silently. → Task 1 test `staleRefusedAsClock`.
- The same app has different ids on Google TV, LG and Samsung (`com.netflix.ninja`, `netflix`, `11101200001`): matched by family, and never offered where the app isn't installed. → Task 3 tests `familyAcrossMakers`, `notInstalledNotOffered`.
- Profile names differ by case or spaces ("Mahit " vs "mahit"): the same person; Guest never. → Task 3 test `nameNormalised`.
- A TV already in another home joins this one: it leaves the old home first (asked), never holds two keys. → Task 4 test `joinLeavesOldHome`.

---

### Task 1: Seal (sealed messages)

**Files:**
- Create: `app/src/dev/mahit/tv/Seal.java`
- Test: `tools/SealTest.java`, run from `tools/check.sh` with the other pure tests (the `javac … && java` list at the top)

**Interfaces:**
- Produces: `static String seal(byte[] key, String from, long now, JSONObject body)` (hex box; adds `from`, `at`); `static String seal(byte[] key, String from, long now, JSONObject body, byte[] nonce)` (tests and vectors only); `static Opened open(byte[] key, String hex, long now, Seen seen)`; `final class Opened { final int status; /* OK, BAD, CLOCK, REPLAY */ final JSONObject body; }`; `final class Seen { boolean fresh(byte[] nonce, long now); }` (5-minute memory, at most 2 000 nonces); `static byte[] hex(String)`, `static String hex(byte[])`.
- JSON in plain-Java tests: `tools/testjson`'s `org.json` stands in ahead of android.jar (`tools/check.sh`, the weather parser's lines); run every new test that way.

- [ ] **Step 1: Write the failing test** — `roundTrip` (open(seal(x)) == x, status OK), `tamperedRefused` (flip one byte → BAD), `wrongKeyRefused`, `staleRefusedAsClock` (at = now − 121 000 → CLOCK; now + 121 000 → CLOCK), `replayRefused` (same box twice → REPLAY), `vector` (key = 32 × 0x11, nonce = 12 × 0x22, from "tv1", at 1 700 000 000 000, body `{"kind":"places"}` → a fixed hex the test pins; the same hex is Task 8's vector).
- [ ] **Step 2:** `tools/check.sh android` → fails (no `Seal`).
- [ ] **Step 3:** Implement with `Cipher.getInstance("AES/GCM/NoPadding")`, `GCMParameterSpec(128, nonce)`, `updateAAD("welly-handoff-1")`, `SecureRandom` nonces.
- [ ] **Step 4:** `tools/check.sh android` → `SealTest: N checks passed`.
- [ ] **Step 5:** Commit `Continue on any TV: sealed messages (Seal)`.

### Task 2: Spake2 (pairing with a short code)

**Files:**
- Create: `app/src/dev/mahit/tv/Spake2.java`
- Test: `tools/Spake2Test.java` (in `check.sh`)

**Interfaces:**
- Produces: `Spake2(boolean joiner, String code, String idJ, String idH)`; `byte[] message()` (X or Y, unsigned big-endian, 256 bytes); `boolean receive(byte[] theirs)` (false if not in the group: 1 < v < p−1 and v^q = 1); `byte[] myConfirm()`, `boolean checkConfirm(byte[] theirs)` (constant-time), `byte[] sessionKey()` (32 bytes); `static String arrows(String udlr)` ("UDLRUD" → "↑↓←→↑↓", for the screen); `static String newCode(SecureRandom r)` (six of U D L R). Package-private `Spake2(…, BigInteger fixedSecret)` for vectors.
- Algorithm: exactly the Protocol section's SPAKE2.

- [ ] **Step 1: Write the failing test** — `sameCodeAgrees` (both session keys equal, both confirms check), `wrongCodeFails` (confirms don't check, keys differ), `rejectsOutsideGroup` (0, 1, p−1, p refused), `codeShape` (newCode is 6 of `UDLR`; arrows maps), `vector` (fixed secrets x = 3, y = 5, code "UDLRUD", ids "J","H" → pinned hex of X, Y, sessionKey; reused by Task 8).
- [ ] **Step 2:** run → fails. **Step 3:** implement (`BigInteger.modPow`, `modInverse`; RFC 3526 #14 prime as a hex constant). **Step 4:** run → passes.
- [ ] **Step 5:** Commit `Continue on any TV: pairing by a code of six arrows (SPAKE2)`.

### Task 3: Offers (which place is offered, and how)

**Files:**
- Create: `app/src/dev/mahit/tv/Offers.java`
- Test: `tools/OffersTest.java` (in `check.sh`)

**Interfaces:**
- Produces: `static final class Place` (the Protocol's Place fields, `json()`, `static Place from(JSONObject)`); `static String profileKey(String name)` (trim, lower-case, collapse spaces); `static String family(String pkgOrAppId)` (table: netflix, youtube, smarttube→youtube, prime, disney, max, hulu, plex, jellyfin, spotify, apple_tv, paramount, peacock, crunchyroll; Android packages, LG ids, Samsung ids; unknown → the id itself); `static Place pick(List<Place> held, String thisTv, String profileName, String role, Set<String> installedFamilies, Set<String> notNow, Set<String> hidden, long now)` (null = no offer); `static boolean shouldSend(Place last, Place now)` (state change, app change, or ≥ 30 s since `last.at` while playing); `static String label(Place p)` ("Continue {title}" / "Continue in {app}" when no title, and `· {time} left` only when `p.exact`); `static boolean exact(String family)` (an empty set until the TCL check fills it).
- Rules in `pick`: not from `thisTv`; same `profileKey`; role Guest → null; a kids role only kids places, and the caller has already filtered `installedFamilies` by `Kids.fits`/`AppLock.shown`; `now − at ≤ 4 h` or still playing; `pos/dur < 0.95` (unknown dur passes); family installed here; not in `notNow` (key `tv|profile|family|title`), not hidden; newest `at` wins.

- [ ] **Step 1: Write the failing test** — `newestWins`, `fourHoursThenGone`, `playingStillOffered` (playing, at = now − 5 h with heartbeats → offered while `at` is fresh; stale playing with no heartbeat for 4 h → gone), `finishedNotOffered` (95 %), `nameNormalised` ("Mahit " = "mahit"), `guestNever`, `kidsOnlyKids`, `notInstalledNotOffered`, `familyAcrossMakers` (`com.netflix.ninja`, `netflix`, `11101200001` → netflix), `notNowSticks`, `ownTvNotOffered`, `shouldSendRules`, `labelNoTimeUnlessExact`.
- [ ] **Step 2:** run → fails. **Step 3:** implement. **Step 4:** run → passes.
- [ ] **Step 5:** Commit `Continue on any TV: which place is offered (Offers)`.

### Task 4: TvHome (the home's key and its TVs)

**Files:**
- Create: `app/src/dev/mahit/tv/TvHome.java`
- Test: `tools/TvHomeTest.java` (in `check.sh`)

**Interfaces:**
- Consumes: `Seal`, `Spake2`.
- Produces: `static TvHome at(File filesDir)` (file `files/tvs/home.json`, written atomically, a broken file set aside, never wiped); `String tvId()` (random 8 bytes hex, made once), `String name()` (`Prefs.tvName()`, else "TV" + 4 hex), `byte[] key()` (null = not in a home), `String home()` (random id of the home), `List<Member> members()`; `Member {tv, name, host, port, web, seen}`; `void saw(String tv, String host, int port)` (address moved → updated; only private IPv4); `void join(byte[] key, String home, List<Member> m)` (replaces any old home: the caller asked first); `void leave()`; `byte[] forget(String tv)` (drops it, makes and stores a new key, returns it for `members` to the rest); `static String send(Member m, String kind, JSONObject body)` (client: plain socket HTTP POST `/handoff/msg`, 1.5 s connect, 8 s read, opens the sealed answer; throws `IOException` with a plain reason); `Pairing hostPairing(SecureRandom)` and `Pairing joinPairing(String code, String hostTv)` wrapping `Spake2` with the 2-minute and 3-try limits.

- [ ] **Step 1: Write the failing test** (against a temp dir): `keepsIdAndKey`, `addressMovesById`, `publicAddressRefused` (8.8.8.8 not stored), `joinLeavesOldHome` (second `join` replaces key, home and members), `forgetMakesNewKey` (new key ≠ old, member gone), `codeExpiresAndTries` (2 min; 3 wrong confirms end it), `brokenFileSetAside`.
- [ ] **Step 2:** run → fails. **Step 3:** implement. **Step 4:** run → passes.
- [ ] **Step 5:** Commit `Continue on any TV: the home's key and its TVs (TvHome)`.

### Task 5: Handoff in `:keys` (server, finding TVs, what plays)

**Files:**
- Create: `app/src/dev/mahit/tv/Handoff.java`
- Modify: `RemoteKeys.serviceStarted/serviceStopped` (start/stop beside `PhoneRemote`), `ProfileManager.unlock`/`lock` (write `files/handoff-profile.txt`: `name\nrole`, empty when locked, as `AppLock.profileChanged` writes for `:keys`), `Prefs` (`handoffOffer()`, `handoffShare()`, both default true, kept in a file `:keys` reads, as `glow.txt`)
- Test: `tools/HandoffTest.java` for the pure parts (HTTP head parsing, the code popup's text, which session is "the one playing")

**Interfaces:**
- Consumes: Tasks 1–4.
- Produces: `static void start(AccessibilityService s)`, `static void stop()`; `static final String ACTION = "dev.mahit.tv.HANDOFF"` (Settings → `:keys`); the offers file `files/handoff-places.json` (every held Place, written atomically) plus broadcast `Handoff.PLACES` (`:home` re-reads); `static String held(Context c)` for `:home`.
- Behaviour:
  - Listens only while `key() != null` or a pairing is open; UDP 7083 answers `welly-tv?` only to private addresses.
  - Media sessions through `NowPlaying.component` with `OnActiveSessionsChangedListener` and `MediaController.Callback` (no polling); title from metadata, else that app's newest `WatchNext` entry; link from `WatchNext` as `WellyTools.moveToTv` does; on `Offers.shouldSend` and `ACTION_SCREEN_OFF` sends `left_off` to every member (skip while `handoffShare()` is off or the profile file is empty/Guest).
  - Answers `places`, `take` (pause the matching session, answer the fresh Place), `gone`, `members`, `play_here` (starts `HomeActivity` with `EXTRA_PLAY_HERE` = the place JSON; an accessibility service may start it), `moved` (the banner: a `Reminders.Popup`-style window, "Moved to {name}", button "Move back" focused, 8 s; OK → `take` from that TV, `seekTo` its position, `play()` locally).
  - Pairing host: `pair/start` shows the six arrows in the key service's window for 2 minutes; `pair/1`, `pair/2` per Protocol; on success sends `members` to all.
  - On wake (`ACTION_SCREEN_ON`) and on `HomeActivity` resume (broadcast `Handoff.ASK`), asks every member `places` and merges (newest `at` per `tv|profile|family`).
- [ ] **Step 1: Write the failing test** for the pure parts (`parseHead` limits, `pickSession` prefers playing, `bannerText`).
- [ ] **Step 2–4:** run → fails, implement, run → passes; `./build.sh` → `Built Welly.apk`.
- [ ] **Step 5:** Commit `Continue on any TV: the key service keeps and shares where each profile left off`.

### Task 6: The offer on Home, OK, Not now, Welly, and the push

**Files:**
- Modify: `HomeView` (`syncBackgroundFocus` and the hero/shelf zone; kids Dock), `HomeActivity` (`EXTRA_PLAY_HERE`; send `Handoff.ASK` on resume), `AppMenuView` (one row "Not now"), `WellyTools` (`playHere` reachable from `HomeActivity`; new `continue_here`; `moveToTv` and `watchTab` use `TvHome.members()`), `WellyRules` (line for `continue_here`), `McpTools` + `tools/mcp-coverage.txt` (`tv_continue_here`), `MoveTv` (keep `privateIp`, `pick`, `resume`; drop `targets`/`SECRET`/`call`), `Secrets` (drop `MOVE_TO`), `tools/send_key.py` (drop `move_to`), `tools/MoveTvTest.java` (pick over members)
- Test: `tools/MoveTvTest.java` updated; `tools/OffersTest.java` unchanged

**Interfaces:**
- Consumes: `Handoff.held`, `Offers.pick/label`, `TvHome.send`.
- Produces: `HomeActivity.EXTRA_PLAY_HERE` (Place JSON); `WellyTools` tool `continue_here {tv?}`.
- Behaviour (spec §4): with an offer for the current profile and the TV tab showing, the Top Shelf shows it at once as the big picture (skip `DWELL_MS`; also when `Prefs.topShelf()` is `picks` or `off`), focus on it (`Z_HERO`), TMDB backdrop by title as Up Next does; ↓ goes to the Dock and the clock scene returns. Kids: the first poster of the big Dock, focused. OK → background thread `take` (1.5 s, else the held place) → `playHere` on the main thread → a toast "Opening on this TV…" if the app hasn't come up in 1 s → `moved {to: this TV}` to the source. Hold OK → "Not now" (kept per profile for the place's key until it's played again). `play_here` from `move_to_tv` goes through `EXTRA_PLAY_HERE`. Failures say one plain line ("{app} isn't on this TV").
- [ ] **Step 1:** update `MoveTvTest` to pick from members (`pick(members, "the bedroom")`), run → fails.
- [ ] **Step 2:** implement; `./build.sh`; run tests → pass; `python3 tools/translate.py` and fill every catalogue; `--check` passes.
- [ ] **Step 3:** Commit `Continue on any TV: the offer on Home, Not now, continue_here, and move_to_tv on the home's key`.

### Task 7: Settings › System › Other TVs (Android)

**Files:**
- Modify: `SettingsActivity` (a page `P_OTHER_TVS` under System, built like Connect Claude's `P_CLAUDE`: rows This TV's Name (opens About This TV's name), Add a TV, each paired TV (OK → Forget, asks first), Continue from Other TVs, Share What Plays Here; manager only; Unavailable without the key service or Now Playing via `SettingsActivity.need`/`Capabilities.missing`), `Catalog` (`other_tvs.continue_here` S, `other_tvs.share` S, `other_tvs.page` O), `tools/settings-keys.txt`
- Add a TV: lists Wellys found by UDP (and `hello`), pick one → `pair/start` → the arrows pad (`PasscodePad`, six presses) → `pair/1`, `pair/2` → "Paired with {name}" or "That code didn't match" (tries left) / "The code ran out".

- [ ] **Step 1:** add the Catalog keys to `settings-keys.txt`; `python3 tools/test_settings_catalog.py` fails until the rows exist.
- [ ] **Step 2:** implement; `./build.sh`; `test_settings_catalog.py` passes; translations filled.
- [ ] **Step 3:** Commit `Continue on any TV: Settings › System › Other TVs`.

### Task 8: The web's crypto (ES5)

**Files:**
- Create: `web/handoff-crypto.js` (`HandoffCrypto`: `sha256(bytes)`, `hmac(key, bytes)`, `aesGcmSeal(key, nonce, plain, aad)`, `aesGcmOpen(…)`, `bigModPow`, the SPAKE2 joiner with the same API as `Spake2`, `seal/open` with the Protocol's box), added to `web/index.html` and `tools/webapp.py`'s list
- Test: `tools/web-handoff-test.js` (in `check.sh web`)

- [ ] **Step 1: Write the failing test** — SHA-256 and HMAC on the FIPS/RFC 4231 vectors; the Task 1 seal vector byte for byte; the Task 2 SPAKE2 vector (X, Y, session key); a round trip; a tampered box refused.
- [ ] **Step 2:** `node tools/web-handoff-test.js` → fails. **Step 3:** implement (plain arrays of bytes; 2048-bit modpow on 16-bit limbs is enough). **Step 4:** passes; `tools/check.sh web` passes (ES5 grep).
- [ ] **Step 5:** Commit `Continue on any TV: the same sealing and pairing for LG and Samsung`.

### Task 9: LG and Samsung: pairing, the offer, and what they can share

**Files:**
- Create: `web/handoff.js` (finding a TV: the TV's own address from `tv.js` (webOS connection manager, Tizen `webapis.network.getIp()`), then `GET /handoff/hello` on its /24, 16 at a time, 800 ms each; pairing with the arrows; `places` on Home open; `take` + open on OK; `left_off` with app only when Welly opens an app; state in `localStorage` key `welly.handoff`)
- Modify: `web/home.js` (the offer at once, focused, as Android), `web/settings.js` (Other TVs page), `web/tv.js` (open an app with a title where known: a table per family, empty until checked on a TV; LG: `ssap://com.webos.applicationManager/getForegroundAppInfo` and `ssap://media.controls/pause`, adding their permissions to the manifest's list), `web/index.html`, `tools/webapp.py`
- Test: `tools/web-handoff-test.js` gains `offerOnHome` in the preview's stand-in (a fake TV answering `hello`, `places`, `take`), as `web-move-test.js` drives the browser.

- [ ] **Step 1:** write `offerOnHome` (Home opens with the offer focused; OK calls `take` then opens the app; a home without a Google TV shows the Other TVs note), run → fails.
- [ ] **Step 2:** implement; `tools/check.sh web` passes; translations filled.
- [ ] **Step 3:** Commit `Continue on any TV: LG and Samsung offer, open, and tell the others what they opened`.

### Task 10: Notes, checks, PR

**Files:**
- Modify: `CLAUDE.md` (replace the Move to another TV paragraph: Handoff, TvHome, the Protocol in two lines, `:keys`, the rules), `docs/notes/TODO.md` §11e (build done; TCL check, two TVs, LG/Samsung left), `README` only if it describes `move_to`

- [ ] **Step 1:** `tools/check.sh` → passes end to end.
- [ ] **Step 2:** a fresh reviewer reads the whole branch against the spec (security first: nothing secret logged, private addresses only, every message sealed).
- [ ] **Step 3:** Commit, push `after-home` to `welly` (never `upstream`), open the PR (no attribution lines), merge once checks pass.
