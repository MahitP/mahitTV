# How it works

<!-- Moved from the README when Welly became its own project (WELLY-PLAN.md phase 5). -->

## What it changes

- It becomes the home screen and, unless `screensaver=false`, the screensaver.
- Picking Continue Watching in Settings grants `READ_TV_LISTINGS` with `pm grant` through the TV's own ADB; *Original* takes it back with `pm revoke`. Pictures come only from the TV (`content://`, `android.resource://`), never from the network.
- It turns off, without uninstalling:
  - the stock home screen and screensaver (the screensaver stays with `screensaver=false`);
  - Google TV's recovery home, Play Games and YouTube Music;
  - on TCL TVs, messages, store demo, hotel menu, manuals, mirroring and logging apps;
  - on Philco TVs, AI PONT (promo channels and app downloads) and the manual;
  - on Multilaser TVs, Anoki's screen-content recognition (ACR), the store demo and the manual;
  - on KTC-made TVs (NextStar), Anoki's screen-content recognition (ACR), the store demo and the manual;
  - Google Assistant, only with `disable_assistant=true`.
- On Google TV, the Assistant's results for films and shows come from Google TV's home app, which is off in Welly mode: asking it to play a show can end in "Sorry, I don't understand", and a search can show only YouTube videos. Opening apps, questions and apps' own voice search (YouTube's, for one) still work; *Original* brings it all back.
- On TCL TVs, the remote's Netflix, YouTube and Prime buttons keep working through a small accessibility service that only reads those buttons. Pick what each one opens in *Welly* → *Remote Buttons*; *Original* turns the service off. The Settings button opens TV Settings; in *Remote Buttons* it can open *Quick Settings* instead, a panel over what's playing (Inputs, Display, Sound, Network, Bluetooth, Accessibility and all settings) in place of Google TV's, which is part of its home screen. On TCL TVs with Android 11 the service stays off, since with it the TV moved the volume two steps per press: there the buttons work on Welly's home screen. On Vestel-made TVs (F&U and other store brands) and Xiaomi (Formovie) projectors the same goes for the Netflix button, and on KTC-made TVs (NextStar) for the Tabii button. On Sony TVs, the BRAVIA CORE, Netflix, Disney+, Prime Video, YouTube and Crunchyroll buttons (and Google Play or SonyLIV, on remotes that have them) can each open the app you pick, or keep Sony's default. On Sony's Google TV models, where those buttons went through Google TV's home screen, they open their own apps unless you pick otherwise. On Xiaomi TVs whose remote has a Mi button instead of Home, that button opens Welly instead of PatchWall (or, if you pick it, PatchWall as before, or another app). On Xiaomi TVs, the YouTube button opens YouTube again (Google TV's home screen answered it), and the PatchWall button can open the app you pick. On Xiaomi TVs sold in Russia, the same goes for the Okko, VK, Rutube, KION, Wink and IVI buttons, which keep Xiaomi's default until you pick another app. On Hisense TVs, the Prime Video, YouTube, Disney+, All Apps, Settings and profile buttons, which Google TV's home screen answered, open what you pick (All Apps opens Welly's own; Netflix stays with the TV). On the Google TV Streamer, the YouTube, Netflix and ★ buttons can each open the app you pick or Welly's All Apps: YouTube opens YouTube (Google TV's home screen answered it, and ★ too), and Netflix and ★ keep Google's default until you pick something, so ★ does nothing in Welly mode until then. On the JVC G24 (Skyworth), whose Inputs and Settings buttons need Google TV's home screen, Inputs opens the TV's list of inputs and Settings a small Quick Settings panel (Picture, Sound, Inputs, Wi-Fi, Bluetooth and TV Settings). On any of these TVs, setting every button to *Nothing* (or the brand's default) turns the service off.
- With *Settings* → *Now Playing widget* on (it starts off), what an app is playing shows in place of the prices while it plays, on the home screen and the screensaver. Android hands that only to a notification listener, so turning the widget on allows ours through the TV's ADB; turning it off, *Original* and the switch back after crashes take it away. Where the TV refuses it, the row says so.
- On HY300 projectors, whose stock home screen was the only way to them, Control Center gets *Keystone* (keystone, zoom and projection mode) and *Screen Mirroring* (the projector's Miracast receiver), and HDMI opens through the projector's own player.
- *Settings* → *Recent Apps* (off by default, Google TV and Android TV) puts *Recent Apps* in Control Center, and on the remote's app-switch key where it has one; *Drawer and Home twice* also opens it with two quick presses of Home (not on Xiaomi TVs, whose remote sends one press as several), and *Top Buttons* can add it as a round button. It shows the open apps over the blurred home screen: OK opens one, ▲ closes it. Closing stops the app (`am force-stop`), so it starts from scratch next time; the TV's own pieces, what its inputs and remote need, apps whose accessibility service is on, and the keyboard can't be closed. It reads the list only while it's open, with `dumpsys activity recents` and `ps -A` through the TV's ADB.
- On Google TV, Android TV and Fire TV, hold OK on a top button or shelf app to move it directly on Home: ◀ ▶ changes its position, OK saves, and Back cancels. Leaving Home also cancels an unfinished move. A short press still opens the item; the Shelf and Top Buttons editors in Settings remain available.
- *Welly* → *Top Buttons* → *App Store* (Google TV, Android TV and Fire TV) adds a shopping-bag shortcut to the top of the home screen. It opens Google Play or, on Fire TV, Amazon Appstore. OK adds or removes it; ◀ ▶ moves it next to Live TV or wherever you prefer. It starts off, and is unavailable when neither supported store can be opened.
- *Settings* → *At power-on* (Google TV and Android TV, where the TV has live TV) decides what shows after the TV starts from off; waking from standby is left alone. *TV's choice* (the default) changes nothing. *Home screen* gives the screen back to Welly when the TV's live TV app puts itself on top during the start, as some MediaTek TVs do, but only if no key has been pressed since the home screen came up. *Live TV* opens live TV about 10 seconds after the home screen comes up, unless a key was pressed first (on Sony, Sony's TV app, which remembers the last input and channel).
- *Welly* → *Sleep Timer* turns the TV off after 5 minutes to 4 hours, with the minutes left over any app (top center, or the corner you pick). It presses the remote's Sleep key through the TV's own ADB, so it works in Welly mode; *Original* stops it.
- Picture, sound, inputs, remote pairing, Google services and the Play Store are on a protected list, checked before every change, and so are Android's own pieces and factory menus. Before anything goes off, the TV is asked whether its inputs or its remote's Input key depend on it; those stay on.
- On Google TV, the setup app goes off before the stock home screen and comes back after it, so its recovery screen never takes over the Home button in between.
- Apps that saved a Wi-Fi network are never turned off, since Android would erase the network. If the TV's first setup saved yours, the switch asks you to forget the network and connect again in Settings first (saved networks out of range don't show there; Claude Code can remove them).


## How it works

- **A plain Android app, no Gradle, no libraries.** [`build.sh`](../../build.sh) runs aapt2 → javac → d8 → zipalign → apksigner and makes a 2 MB APK.
- **It uses the TV's own ADB, from inside the TV.** The app connects to `127.0.0.1:5555` with its own key (that's the *Allow USB debugging?* prompt) and runs the same commands you would: `cmd package set-home-activity`, `settings put secure screensaver_components`, `pm disable-user`, `pm grant` / `pm revoke` for Continue Watching, and, while Recent Apps is open (it starts off), `dumpsys activity recents`, `ps -A -o NAME`, `settings get secure enabled_accessibility_services` and `default_input_method`, and `am force-stop` for an app you close. Nothing listens to the network.
- **Drawn by hand on one Canvas**, with Android 13 shaders for the frosted glass and the sky (plain fills on Android 8 to 12, with lighter shadows and no GPU layers on 8 to 11 for their older GPUs).
- **A safety net.** A watchdog in a separate process brings back the stock home screen after three crashes in five minutes, and a boot check keeps your choice after TV updates.
- **On LG and Samsung, the same design in plain HTML, CSS and JavaScript** ([`web/`](../../web)), written for the Chromium of older TVs, with no frameworks. [`webos/build.py`](../../webos/build.py) packs it with `config.properties` into an `.ipk` without LG's tools, and [`webos/install.py`](../../webos/install.py) installs it through Developer Mode; on LG it lists and opens apps through the TV's own service bus (Luna), as LG's launcher does. [`tizen/build.py`](../../tizen/build.py) packs the same app into a Samsung `.wgt`, which uses Tizen's web APIs for the apps and the inputs. To preview it on a computer: `python3 webos/build.py --preview`, then open `out/webos/index.html` (a stand-in lists sample apps).
- **Continue Watching** reads Android TV's Watch Next list (what apps share about what you're watching). Only picking it grants `READ_TV_LISTINGS` through the TV's ADB; *Original* revokes it. Pictures load only from the TV (`content://`, `android.resource://`), never from the network.
- **Data** comes only from TMDB (trending titles, new releases and which app streams what in your country), Open-Meteo (forecast, sunrise and sunset), optionally Binance (24-hour prices when `show_crypto=true`), optionally Watchmode (the picks' own pages in their apps, with a `watchmode_key`), optionally your Plex server (with a `plex_url`), optionally your Immich server (your photos, with an `immich_server` and its key) and optionally Trakt (what you're watching and your watchlist, with a `trakt_client_id`, once you sign in on the TV).

| File | What it is |
|---|---|
| [`HomeView.java`](../../app/src/dev/mahit/tv/HomeView.java) | The home screen |
| [`HomeMode.java`](../../app/src/dev/mahit/tv/HomeMode.java) | Switching between Welly and Original |
| [`Adb.java`](../../app/src/dev/mahit/tv/Adb.java) | The TV's own ADB, from inside the TV |
| [`Recs.java`](../../app/src/dev/mahit/tv/Recs.java) | The picks (TMDB) |
| [`KeyPage.java`](../../app/src/dev/mahit/tv/KeyPage.java), [`Qr.java`](../../app/src/dev/mahit/tv/Qr.java) | The TMDB and Watchmode keys sent from a phone, and the QR code |
| [`WatchNext.java`](../../app/src/dev/mahit/tv/WatchNext.java) | Continue Watching from the TV's lists |
| [`WatchArt.java`](../../app/src/dev/mahit/tv/WatchArt.java) | Continue Watching pictures, only from the TV |
| [`HomeData.java`](../../app/src/dev/mahit/tv/HomeData.java) | Weather and prices |
| [`HomeApps.java`](../../app/src/dev/mahit/tv/HomeApps.java) | The shelf, inputs and All Apps |
| [`DreamView.java`](../../app/src/dev/mahit/tv/DreamView.java) | The screensaver |
| [`SettingsActivity.java`](../../app/src/dev/mahit/tv/SettingsActivity.java) | The settings screen (the app's icon) |
| [`Prefs.java`](../../app/src/dev/mahit/tv/Prefs.java) | Settings changed on the TV |
| [`RemoteKeys.java`](../../app/src/dev/mahit/tv/RemoteKeys.java) | The remote's app buttons (TCL, Sony, Xiaomi and others) |
| [`RecentsOverlay.java`](../../app/src/dev/mahit/tv/RecentsOverlay.java), [`ScreenBlur.java`](../../app/src/dev/mahit/tv/ScreenBlur.java) | Recent Apps, over a blurred copy of the screen |
| [`Watchdog.java`](../../app/src/dev/mahit/tv/Watchdog.java) | The safety net |
| [`web/home.js`](../../web/home.js) | The home screen on LG TVs |
| [`web/tv.js`](../../web/tv.js) | The TV's apps and inputs, on LG and Samsung |
| [`webos/build.py`](../../webos/build.py), [`webos/install.py`](../../webos/install.py) | The LG app package and its install |
| [`tizen/build.py`](../../tizen/build.py) | The Samsung app package |

The website ([tv.mahit.dev](https://tv.mahit.dev)) is in [`docs/`](..): plain HTML, CSS and JS on GitHub Pages, with the web app as its demo.

## Translations

On Google TV, LG and Samsung, each language is one file, [`app/assets/i18n/<lang>.json`](../../app/assets/i18n), keyed by the
English text in the code. *Automatic* follows the TV's language and uses any language that has a file (English otherwise); *Home
Settings* → *Language* lists them all. Today: English, Portuguese, Spanish, German, French, Italian, Dutch, Polish,
Swedish, Danish, Norwegian, Finnish, Czech, Romanian, Turkish, Russian, Ukrainian, Greek, Japanese, Korean, Simplified
and Traditional Chinese, Hindi, Telugu, Indonesian, Vietnamese and Thai, plus Arabic and Hebrew on Google TV. Portuguese, Spanish, German, Russian, Thai and Turkish were translated by hand and are the
reference (fix them by hand); the others were machine-made, and corrections from native speakers are welcome.

- **Add a language:** `python3 tools/translate.py --new ca`, then fill `app/assets/i18n/ca.json` by hand, or with
  `ANTHROPIC_API_KEY` set, `python3 tools/translate.py --fill --lang ca` (only the strings go to the API).
- **After changing text in the code:** `python3 tools/translate.py` lists what each language lacks; `--fill` translates
  only that (the hand-translated ones, Portuguese, Spanish, German, Russian, Thai and Turkish, are left for a person
  unless `--lang` names them), `--prune` drops strings the code no longer uses.
  Run `python3 tools/translate.py --check` to validate all catalogues without writing files.
- Text built at runtime has placeholders (`"{n} min ago"`), so each language puts the words in its own order. A key
  like `"unit|Automatic"` is the same English in another place, where a language may need another word.
- Counts have plural forms: `"plural|one:{n} season|other:{n} seasons"` is translated with one form per plural
  category the language uses (Russian `"one:{n} сезон|few:{n} сезона|many:{n} сезонов|other:{n} сезона"`, Japanese
  just `"other:{n}シーズン"`), and Android's plural rules pick the one for each number.
- **Right to left:** Arabic and Hebrew are on Google TV and Android TV only. On Android 10 and later the screens are
  mirrored so they read right to left; Android 8 and 9 get the translated text without the mirroring. The LG and
  Samsung web app leaves them out, because its layout isn't mirrored.
- **Limits:** Chinese, Japanese, Korean, Hindi, Telugu, Arabic and Hebrew are drawn with the TV's system font (Inter
  has no such letters).

## Privacy

No accounts, no analytics, no tracking. The app talks to TMDB, Open-Meteo (with the coordinates you set, or your time zone's main city), YouTube's public channel feeds and thumbnails for the YouTube tile, and Binance only when `show_crypto=true`, Watchmode only when you set a key, your Plex server only when you set a `plex_url`, your Immich server only when you set one, and Trakt (api.trakt.tv and auth.trakt.tv) only when you set a `trakt_client_id` and sign in on the TV. With `home_assistant_url` set and *Settings* → *Home Assistant* on, it talks to that server, yours, and to no other: only while Control Center is open, to read the states of the entities you listed and to call the one you press. Turned off, nothing is asked of it, and the names it read are forgotten. On Google TV and Android TV, the APK from the release asks GitHub (api.github.com) once a week, or when you press *Updates*, for the latest release, and when there's a newer one downloads it from github.com and GitHub's download server (release-assets.githubusercontent.com); a build you made yourself asks only when you press *Updates*. The *Now Playing widget* reads what apps are playing (title, artist, the app) through a notification listener, the only way Android shares it: Welly allows the listener only while the widget is on, never reads a notification with it, and asks Android to unbind it as soon as it connects, so it stays unbound. What's playing never leaves the TV. While *Settings › Location & Media › TMDB Key* or *Watchmode key* shows its QR code (5 minutes at most), the TV answers on your home network at that code's address, for one key; the key goes only to that service, to check it. Continue Watching (Settings) reads what your apps note on the TV itself and shows only pictures already on the TV: it downloads nothing. *Settings* → *Status icons* reads only whether the TV has Wi-Fi or Ethernet, a Bluetooth audio device and a mounted USB drive, and only while the row is on: on Android 12 and newer it asks for *Nearby devices* (BLUETOOTH_CONNECT) for the Bluetooth part, and none of it leaves the TV. Your settings stay on your computer and your TV. With a `gemini_key`, asking Welly sends Google's Gemini the question, the last few messages, what you told Welly about yourself (the newest 40 things), your last five titles, a one-line guess at your taste (genres, length, era), the YouTube channels from an imported history (never its shows or films) and what its tools looked up for the answer; the names of the people in the house and network addresses are taken out first. *Settings › Welly › Where Welly Thinks* keeps a profile on your own Mac (`ollama_url`) or on the TV, where nothing is sent; Kids and Guest never use Gemini. What Welly remembers (what you told it and a year's diary of what you watched) stays in the TV's own storage, per profile: *Settings › Welly › What Welly Remembers* lists it, OK on a line forgets it, and *Learn From What I Watch* stops the diary. Saying "I hate horror", "call me Max", "forget that" or "that wasn't me" is handled on the TV and never sent. The diary looks each title's genres and people up on TMDB once. Suggestions are chosen and ordered on the TV from your taste, not by the AI, and "not for me" or "I loved that" is handled there too. Asking about your team reads ESPN's public schedule for that team. Asking Welly who or what something is sends only those words to Wikipedia (your TV's language, else English). Routines ("when I say movie night…") and the one line Welly shows under its hello (a birthday, the film you stopped, rain later) are kept and worked out on the TV, and send nothing; *Settings › Welly › Suggestions* turns the line off. On LG and Samsung, Welly follows the same rules: what you tell it stays in that profile's storage on the TV, "call me Max" or "forget that" is never sent, names and network addresses are hidden from Gemini or your Mac, Guest never uses Gemini, and *Settings › Welly › Where Welly Thinks* can keep a profile on the TV, where nothing is sent.

