# Welly: making it its own project

The owner's wish, 2026-12-14: the project has grown far past the fork it started from (392 commits, 142,000 lines
added, 899 files changed since Free My TV), so it becomes its own thing, with its own name, look, home and releases.

Decisions (the owner's answers, 2026-12-14):

| | Choice |
| --- | --- |
| Name | **Welly**, after the assistant that already lives in it. The assistant keeps the name: Welly the app, Welly who answers. No TV product or launcher uses the name (other apps called Welly exist in wellness and banking, unrelated). |
| Android ID | `io.freemytv` → **`dev.mahit.tv`**. Android sees a new app: the TV moves over once (Phase 7). |
| Updates | Welly's own releases on GitHub, signed with a **new Welly release key** made on the Mac (password in the login Keychain, never shown or committed). |
| Website | A **new Apple-style landing page** at tv.mahit.dev; the live demo moves to tv.mahit.dev/demo. |

## What the research found

Where Free My TV still shows today:

- **README**: Free My TV's whole page, its picture (Free My TV 1.0's "For You" screen, October) and its links to
  `simbasjungles/free-my-tv`. None of Welly's own work is on it: the assistant, Clock Scenes, the house and lights,
  profiles and Kids, Control Center, the dynamic dot, Lyrics, Music Glow, Claude on the TV.
- **The app icon and TV banner**: Free My TV's (the pink TV with sparkles, 2026-10-19).
- **Self-updates** (`Updates.java`): they read `simbasjungles/free-my-tv`'s latest release and trust *its* signing key.
  The owner's builds never download (they only check when asked), but a Welly release could never update itself.
- **The Android ID** `io.freemytv`: the package, 140 Java files' folder, the Secrets provider
  (`content://io.freemytv.secrets`), intents (`io.freemytv.LOCK`…), the logcat tag `FreeMyTV`, the User-Agent, the
  accessibility service's component, and 20 scripts and docs that name it.
- **Code comments**: about 120 lines still say "Free My TV mode" (HomeMode, HomeApps…). Nothing on screen does: the
  TV already says mahitTV, 33 times in the catalogues.
- **LG and Samsung packages**: titled "Free My TV", ids `io.freemytv` and `FreeMyTVio.FreeMyTV`, from `freemytv.io`.
- **docs/**: freemytv.io's old site in English and Portuguese, and its webOS Homebrew repository. GitHub Pages no
  longer publishes it (tv.mahit.dev is the web app).
- **Build output**: `FreeMyTV.apk`, `FreeMyTV-webos.ipk`, `FreeMyTV-tizen.wgt`, `freemytv.keystore`.
- **Claude**: the MCP server is `mahittv` (`~/.config/mahittv`, Keychain `mahittv-claude`, `ui://mahittv/remote`,
  `mahittv://` resources, `mahittv.mcpb`). Nothing is paired yet, so renaming now costs nothing.
- **The repo root**: 20 planning and design documents next to the README, so the front page is a wall of files.
- **GitHub**: `MahitP/mahitTV` is already not a fork, but has no description, topics or homepage. The git remote
  `origin` still points at the original project.

What must stay:

- **The MIT notice.** The license requires keeping `Copyright (c) 2026 Free My TV contributors`. LICENSE keeps it,
  under Welly's own line, and NOTICE credits Free My TV as where it started, with tvOS Launcher, CleanYourTV,
  couch-tv and the rest as now.
- **The safety rules** (CLAUDE.md "Always"): the Original mode, the watchdog, Wi-Fi owners, `setupwraith` order. They
  move to the new names untouched.

## Phases (one PR each)

### Phase 1: the name everywhere you can see it
1. On the TV: the app label, `strings.xml`, every "mahitTV" in the 29 catalogues → "Welly" (translated where the
   word is inflected; it's a name, so most stay as is). Where the assistant and the app could be confused ("Ask
   Welly", "Welly's memory"), the assistant keeps its lines; the app is "Welly" in Settings' About and the setup.
2. The web app: `<title>`, the manifest, the hidden names.
3. LG and Samsung: title "Welly", vendor "Mahit Pulavarthi", ids `dev.mahit.welly` (webOS) and `MahitWelly.Welly`
   (Tizen), the widget id `https://tv.mahit.dev/tizen`.
4. Files: `Welly.apk`, `Welly-webos.ipk`, `Welly-tizen.wgt`; `build.sh`, the two builders, check.sh and CI follow.
5. Claude: the server `welly`, `~/.config/welly`, Keychain `welly-claude`, `ui://welly/remote`, `welly://`,
   `welly.mcpb`, the UDP question `welly?`, tools `tv_*` unchanged (they say what they do). Tests and evals follow.
6. Comments and logs: "Free My TV mode" → "Welly mode", the log tag `Welly`, the User-Agent `Welly`.
7. Check: `translate.py --check`, `tools/check.sh`, and `grep -ri "free my tv\|freemytv"` finds only LICENSE, NOTICE
   and the README's credits.

### Phase 2: the Android ID `dev.mahit.tv`
1. `app/src/io/freemytv/` → `app/src/dev/mahit/tv/` with `git mv` (history kept), `package dev.mahit.tv;` in every
   file and in the JVM tests under tools/.
2. The manifest's package, authorities (`dev.mahit.tv.secrets`, the file provider), intent extras and broadcast
   actions, the accessibility component, the notification listener, the dream.
3. Every script and doc that names it: `send_key.py`, `check_tv.py`, `photos.py`, test-remote.sh, CLAUDE.md's adb
   commands, README.
4. The debug keystore: `welly.keystore` (a new package needs no old signature; keep it out of git as now).
5. Check: the build, every test, `aapt dump badging` shows `dev.mahit.tv`.

### Phase 3: Welly's own updates and releases
1. A Welly release key, made on the Mac: `~/.welly/release.keystore`, its password generated and put straight into the
   login Keychain as `welly-release-apk` (never printed, never committed). Its certificate's SHA-256 becomes
   `Updates.RELEASE_CERT`.
2. `Updates` reads `MahitP/welly`'s releases (Phase 5 renames the repo); `homebrew_repo.py` follows.
3. Version 2.0 (`versionName 2.0`, `versionCode 5`): the first Welly. Releases carry `Welly.apk`, `Welly-webos.ipk`
   and `Welly-tizen.wgt`; CLAUDE.md's Releases section is rewritten for them.
4. Publishing the first release on GitHub waits for the owner's yes (it's public).

### Phase 4: the look
1. A new icon: Welly's face (the same drawing as `WellyDraw`) on a soft glass squircle, light first, one accent;
   the 320×180 TV banner with the wordmark. Made by a script from the app's own drawing, so it stays in step
   (`tools/make_icon.py`), and shown to the owner before it goes in.
2. Fresh screenshots from the current web preview, light and dark, 16:9: Home with a Clock Scene, the Dock and Top
   Shelf, Welly answering, Control Center, Settings, the house and lights, a screensaver, the Claude Remote card.
   `.github/` keeps them as WebP.
3. A social preview image (1280×640) for the repo; GitHub has no API for it, so the owner uploads it in the repo's
   Settings (one click).

### Phase 5: the README and GitHub
1. A new README, short and Apple-like, light first:
   - The icon, **Welly**, one line ("A calm, ad-free home for your TV, with an assistant that runs it."), three links
     (Website · Install · Demo).
   - One big hero screenshot, then four or five features, each a sentence and a picture: the home screen and Clock
     Scenes; Welly, the assistant; your home (lights, doorbell, AC); everyone's TV (profiles, Kids, passcodes); Claude
     on the TV.
   - Install, three short paths (Google TV, LG, Samsung), with "Fire TV and other TVs" folded underneath.
   - "Always reversible": the Original mode, nothing uninstalled, no root.
   - Privacy in one paragraph. Credits: "Welly started as a fork of Free My TV (MIT)" and the other projects.
     License.
2. The long reference that's in the README today (every Settings row, Home Assistant, Plex, photos, keys,
   translations, how it works) moves to `docs/guide/*.md`, linked from the README, so nothing is lost.
3. The 20 planning and design documents move from the root to `docs/notes/` (`git mv`; CLAUDE.md and the code's
   comments that point at them follow), so the repo's front page is the README, the code and a few files.
4. GitHub (public, so each waits for the owner's yes): rename `MahitP/mahitTV` → `MahitP/welly` (GitHub redirects the
   old address), the description, topics (android-tv, google-tv, launcher, webos, tizen, home-screen, mcp), the
   homepage tv.mahit.dev. Locally: the remote `mahittv` → `welly`, `origin` → `upstream` (kept for reference, never
   merged).
5. LICENSE: "Copyright (c) 2026 Mahit Pulavarthi" first, Free My TV contributors kept. NOTICE: "Welly", with Free My
   TV first in the list.

### Phase 6: the website
1. `docs/` becomes Welly's page: a calm, light-first landing page (the hero screenshot in a TV frame, the features with
   their pictures, install, the credits), plain HTML and CSS as now, no build step. freemytv.io's English and
   Portuguese pages and its Homebrew repository go (they're in git history).
2. `pages.yml` publishes the page at tv.mahit.dev and the web app at tv.mahit.dev/demo (`--preview --generic` into
   `demo/`); the README's and the app's links follow.
3. Checked in the browser pane, light and dark, phone width and desktop.

### Phase 7: moving the TV over (with the owner, at the TV)
A new ID is a new app, so the TCL moves once. Nothing is lost that matters:
1. Before: one more `io.freemytv` build with an export (Settings, profiles, Dock and folders, the house, reminders,
   My List, history, cards, scenes; not keys or Claude's tokens; `WellyMove` says what), read over adb only
   (`content://io.freemytv.secrets/export`, shell only, as Secrets is). It's the branch `freemytv-last` (the last
   `io.freemytv` commit plus the export): build it with `freemytv.keystore` and `config.properties` from the old
   checkout, `adb install -r` it over the old app (same key, so its data stays), then
   `python3 tools/move_to_welly.py <IP> save` keeps the zip in `~/.welly/move/` on the Mac.
2. On the TV: mahitTV → Settings → Home Screen → **Original** (everything it turned off comes back).
3. `adb uninstall io.freemytv`, then `adb install Welly.apk`, the TCL `appops` line for `dev.mahit.tv`. Don't open
   Welly yet.
4. `python3 tools/move_to_welly.py <IP> send` writes the zip into Welly (`content://dev.mahit.tv.secrets/import`),
   which unpacks it into its data folder, and stops Welly so it starts from the moved settings. The keys go again
   with `send_key.py` (Immich, Home Assistant, iCal, TomTom…), typed by the owner in their own terminal.
5. On the TV: Welly → Home Screen → **Welly** (the TV asks once to allow debugging for the new app). Then Keep
   Debugging, Up Next and Screen Time again, and pair Claude for the first time.
6. The Fire TV Stick the same way, if the owner wants it there.

### Phase 8: notes
CLAUDE.md, AGENTS.md and the memory say Welly, `dev.mahit.tv`, `MahitP/welly`, the `welly` remote.

## Order and what waits for the owner

Phases 1 to 6 run now, one PR each, without touching the TV. Waiting for a yes: the icon (shown first), renaming the
GitHub repo and its description, publishing the first release, uploading the social preview. Phase 7 runs when the
owner is home, at the TV, together with the install they already planned.
