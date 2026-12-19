#!/usr/bin/env bash
# What CI runs on every pull request (.github/workflows/check.yml). Run it before you push:
#
#   tools/check.sh           # everything
#   tools/check.sh android   # only the Google TV build (needs what build.sh needs)
#   tools/check.sh web       # translations, the LG and Samsung packages, and ES5 (needs Python 3 and Node)
#
# One difference: here ./build.sh uses the newest SDK and JDK you have, while CI uses build-tools 34, android-34 and
# JDK 17, as the README says. A call newer than Android 34 can pass here and fail on the pull request.
set -euo pipefail
cd "$(dirname "$0")/.."
what="${1:-all}"
case "$what" in
  all|android|web) ;;
  *) echo "Usage: tools/check.sh [all|android|web]" >&2; exit 2 ;;
esac

packages="Welly-webos.ipk Welly-tizen.wgt"
kept=""
wallpaper_classes=""
watch_classes=""
restore_packages=false
cleanup() {
  if [ -n "$kept" ] && [ -d "$kept" ]; then
    if [ "$restore_packages" = true ]; then
      for p in $packages; do
        if [ -f "$kept/$p" ]; then mv "$kept/$p" "$p"; else rm -f "$p"; fi
      done
    fi
    rm -rf "$kept"
  fi
  if [ -n "$wallpaper_classes" ] && [ -d "$wallpaper_classes" ]; then rm -rf "$wallpaper_classes"; fi
  if [ -n "$watch_classes" ] && [ -d "$watch_classes" ]; then rm -rf "$watch_classes"; fi
}
trap cleanup EXIT

if [ "$what" = all ] || [ "$what" = android ]; then
  # Welly's Home hold and volume run on the key service, so it can't go off with the buttons, as upstream's does.
  if sed -n '/static boolean serviceWanted/,/^    }/p' app/src/dev/mahit/tv/RemoteKeys.java | grep -q 'keyApp'; then
    echo "RemoteKeys.serviceWanted turns the key service off with the buttons: Home hold and volume need it." >&2
    exit 1
  fi
  # Upstream's "all buttons off" state would leave TCL's Settings button dead: its default opens TV Settings.
  if grep -n 'keysAllOff' app/src/dev/mahit/tv/Prefs.java; then
    echo "Prefs: keysAllOff drops a key's default, and the Settings button stops working." >&2
    exit 1
  fi
  # SoundPool's calls can wait on the audio server: 5 to 16 ms per key on a MediaTek TV, so never in the key handler.
  if grep -nE 'pool\.(play|stop|setVolume)\(' app/src/dev/mahit/tv/Click.java; then
    echo "Click: sounds play on the UI thread (above)." >&2
    exit 1
  fi
  # A renewal has to name the address the person's app registered, or Trakt refuses it and the TV signs out; a
  # Development app can only register localhost. Trakt also wants sign-in requests on its auth host.
  if grep -nE 'urn:ietf|api\.trakt\.tv' app/src/dev/mahit/tv/Trakt.java; then
    echo "Trakt: addresses belong in TraktOauth (above)." >&2
    exit 1
  fi
  # Left leaves the key screen as Back does: its page on the network and the kept-on screen must stop too.
  if ! sed -n '/private void toSidebar/,/^        }/p' app/src/dev/mahit/tv/SettingsActivity.java | grep -q 'stopKeyPage'; then
    echo "SettingsActivity.toSidebar leaves the key page running." >&2
    exit 1
  fi
  wallpaper_classes="$(mktemp -d)"
  javac -d "$wallpaper_classes" app/src/dev/mahit/tv/Wallpaper.java app/src/dev/mahit/tv/WallpaperPicker.java app/src/dev/mahit/tv/AerialCache.java app/src/dev/mahit/tv/AerialRequest.java tools/WallpaperTest.java tools/WallpaperPickerTest.java tools/AerialCacheTest.java tools/AerialRequestTest.java tools/DockRecessTest.java app/src/dev/mahit/tv/RowAccess.java tools/RowAccessTest.java app/src/dev/mahit/tv/TraktOauth.java tools/TraktOauthTest.java app/src/dev/mahit/tv/TimeCheck.java tools/TimeCheckTest.java app/src/dev/mahit/tv/Transport.java tools/TransportTest.java app/src/dev/mahit/tv/TclAppBoot.java tools/TclAppBootTest.java app/src/dev/mahit/tv/AppGrid.java app/src/dev/mahit/tv/YouTubeFeed.java tools/FolderSortTest.java tools/YouTubeFeedTest.java app/src/dev/mahit/tv/AppLayout.java app/src/dev/mahit/tv/FolderNames.java tools/AppLayoutTest.java tools/FolderNamesTest.java app/src/dev/mahit/tv/WellyMove.java tools/WellyMoveTest.java app/src/dev/mahit/tv/WellyRules.java tools/WellyRulesTest.java app/src/dev/mahit/tv/WellyVeil.java tools/WellyVeilTest.java app/src/dev/mahit/tv/WellyTurn.java tools/WellyTurnTest.java app/src/dev/mahit/tv/WellyLine.java tools/WellyLineTest.java app/src/dev/mahit/tv/WellyUndo.java tools/WellyUndoTest.java
  java -cp "$wallpaper_classes" dev.mahit.tv.WallpaperTest
  java -cp "$wallpaper_classes" dev.mahit.tv.WallpaperPickerTest
  java -cp "$wallpaper_classes" dev.mahit.tv.AerialCacheTest
  java -cp "$wallpaper_classes" dev.mahit.tv.AerialRequestTest
  java -cp "$wallpaper_classes" dev.mahit.tv.DockRecessTest   # the Top Shelf never hides the Dock
  java -cp "$wallpaper_classes" dev.mahit.tv.RowAccessTest   # only the manager changes keys and sign-ins
  java -cp "$wallpaper_classes" dev.mahit.tv.TraktOauthTest   # sign-in on the auth host, renewals with the registered address
  java -cp "$wallpaper_classes" dev.mahit.tv.TimeCheckTest   # a wrong time zone is noticed, and the sky ignores it
  java -cp "$wallpaper_classes" dev.mahit.tv.TransportTest   # the session Control Center's playback card follows
  java -cp "$wallpaper_classes" dev.mahit.tv.TclAppBootTest   # TCL's background permission, and nothing else
  java -cp "$wallpaper_classes" dev.mahit.tv.FolderSortTest   # which folder each of this TV's apps goes in
  java -cp "$wallpaper_classes" dev.mahit.tv.AppLayoutTest   # moving apps: the cursor, OK, and the saved layout
  java -cp "$wallpaper_classes" dev.mahit.tv.FolderNamesTest   # a new folder's suggested names
  java -cp "$wallpaper_classes" dev.mahit.tv.YouTubeFeedTest   # the YouTube tile's videos
  java -cp "$wallpaper_classes" dev.mahit.tv.WellyMoveTest   # moving to Welly: no keys, nothing outside the data folder
  java -cp "$wallpaper_classes" dev.mahit.tv.WellyRulesTest   # what Welly may do for each profile, every tool and setting listed
  java -cp "$wallpaper_classes" dev.mahit.tv.WellyVeilTest   # no names or addresses go to a brain
  java -cp "$wallpaper_classes" dev.mahit.tv.WellyTurnTest   # one request: its time, nothing done twice
  java -cp "$wallpaper_classes" dev.mahit.tv.WellyLineTest   # the one line Welly says first
  java -cp "$wallpaper_classes" dev.mahit.tv.WellyUndoTest   # what can be put back, each profile's own
  ./build.sh
  watch_classes="$(mktemp -d)"
  sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
  if [ -z "$sdk" ]; then
    for d in "$HOME/Library/Android/sdk" "$HOME/Android/Sdk" /opt/homebrew/share/android-commandlinetools \
             /usr/local/share/android-commandlinetools /usr/lib/android-sdk; do
      if [ -d "$d/platforms" ]; then sdk="$d"; break; fi
    done
  fi
  android_jar="$(ls -d "$sdk"/platforms/android-*/android.jar 2>/dev/null | sort -V | tail -1)"
  javac -cp "out/classes:$android_jar" -d "$watch_classes" tools/RecsWatchTest.java tools/DebloatTest.java tools/WellyBotTest.java tools/KeepDebuggingTest.java tools/PhoneRemoteTest.java tools/SoundscapeTest.java tools/HolidayTest.java tools/ScreenTimeTest.java tools/AmbientTest.java tools/SpringTest.java tools/GlanceTest.java tools/RemindersTest.java tools/SceneSpecTest.java tools/ClockInkTest.java tools/KidsTest.java tools/HomeAssistantTest.java tools/MoveTvTest.java tools/PerformanceTest.java tools/HistoryTest.java tools/KasaTest.java tools/WallpaperVeilTest.java tools/InsightTest.java tools/PrinterTest.java
  java -cp "$watch_classes:out/classes:$android_jar" dev.mahit.tv.RecsWatchTest
  java -cp "$watch_classes:out/classes:$android_jar" dev.mahit.tv.PrinterTest   # a printer's ink, read over IPP
  java -cp "$watch_classes:out/classes:$android_jar" dev.mahit.tv.ClockInkTest   # the clock reads over its photo
  java -cp "$watch_classes:out/classes:$android_jar" dev.mahit.tv.WallpaperVeilTest   # Settings' text over the blurred wallpaper
  java -cp "$watch_classes:out/classes:$android_jar" dev.mahit.tv.SceneSpecTest   # a sent scene needs all three files
  java -cp "$watch_classes:out/classes:$android_jar" dev.mahit.tv.DebloatTest
  java -cp "$watch_classes:out/classes:$android_jar" dev.mahit.tv.WellyBotTest
  java -cp "$watch_classes:out/classes:$android_jar" dev.mahit.tv.KeepDebuggingTest   # debugging back on, with a back-off
  java -cp "$watch_classes:out/classes:$android_jar" dev.mahit.tv.KasaTest   # Kasa: an address from an older Wi-Fi
  java -cp "$watch_classes:out/classes:$android_jar" dev.mahit.tv.PhoneRemoteTest   # the phone remote: paths, typed text, addresses
  java -cp "$watch_classes:out/classes:$android_jar" dev.mahit.tv.SoundscapeTest   # Control Center's Sounds: levels, fades
  java -cp "$watch_classes:out/classes:$android_jar" dev.mahit.tv.HolidayTest   # Holiday Look: when, and which line
  java -cp "$watch_classes:out/classes:$android_jar" dev.mahit.tv.ScreenTimeTest   # Screen Time: time per app from events
  java -cp "$watch_classes:out/classes:$android_jar" dev.mahit.tv.SpringTest   # a spring that jumps is still drawn
  java -cp "$watch_classes:out/classes:$android_jar" dev.mahit.tv.AmbientTest   # ambience: effect per weather, sun tint phase
  java -cp "$watch_classes:out/classes:$android_jar" dev.mahit.tv.RemindersTest   # Welly's reminders: when a phrase means, the list
  java -cp "$watch_classes:out/classes:$android_jar" dev.mahit.tv.KidsTest   # Kids mode: the lock file, which shows are posters
  java -cp "$watch_classes:out/classes:$android_jar" dev.mahit.tv.MoveTvTest   # Move to another TV: private addresses, which of the home's TVs
  java -cp "$watch_classes:out/classes:$android_jar" dev.mahit.tv.PerformanceTest   # the self-check: lite, the weekly measurement, the setting
  # The weather parser: android.jar's org.json is only stubs on a plain JVM, so tools/testjson's stands in, ahead of it.
  javac -d "$watch_classes/json" tools/testjson/org/json/*.java tools/testjson/android/os/*.java tools/testjson/android/util/*.java
  javac -cp "$watch_classes/json:out/classes:$android_jar" -d "$watch_classes" tools/WeatherParseTest.java
  java -cp "$watch_classes:$watch_classes/json:out/classes:$android_jar" dev.mahit.tv.WeatherParseTest
  java -cp "$watch_classes:$watch_classes/json:out/classes:$android_jar" dev.mahit.tv.GlanceTest   # Glance cards: dates, bins, moon, commute, your cards
  java -cp "$watch_classes:$watch_classes/json:out/classes:$android_jar" dev.mahit.tv.HomeAssistantTest   # Home Assistant: what's offered, names, the AC, the doorbell
  javac -cp "$watch_classes/json:out/classes:$android_jar" -d "$watch_classes" tools/HomeDriversTest.java
  java -cp "$watch_classes:$watch_classes/json:out/classes:$android_jar" dev.mahit.tv.HomeDriversTest   # smart home makers, against pretend devices
  javac -cp "$watch_classes/json:out/classes:$android_jar" -d "$watch_classes" tools/PeopleTest.java
  java -cp "$watch_classes:$watch_classes/json:out/classes:$android_jar" dev.mahit.tv.PeopleTest   # who uses the TV: never without a manager
  javac -cp "$watch_classes/json:out/classes:$android_jar" -d "$watch_classes" tools/SealTest.java
  java -cp "$watch_classes:$watch_classes/json:out/classes:$android_jar" dev.mahit.tv.SealTest   # sealed messages between TVs
  javac -cp "$watch_classes/json:out/classes:$android_jar" -d "$watch_classes" tools/OffersTest.java
  java -cp "$watch_classes:$watch_classes/json:out/classes:$android_jar" dev.mahit.tv.OffersTest   # which place another TV offers
  javac -cp "$watch_classes/json:out/classes:$android_jar" -d "$watch_classes" tools/Spake2Test.java
  java -cp "$watch_classes:$watch_classes/json:out/classes:$android_jar" dev.mahit.tv.Spake2Test   # pairing by a code of six arrows (SPAKE2)
  javac -cp "$watch_classes/json:out/classes:$android_jar" -d "$watch_classes" tools/TvHomeTest.java
  java -cp "$watch_classes:$watch_classes/json:out/classes:$android_jar" dev.mahit.tv.TvHomeTest   # the home's key, its TVs, pairing limits, the message client
  javac -cp "$watch_classes/json:out/classes:$android_jar" -d "$watch_classes" tools/HandoffTest.java
  java -cp "$watch_classes:$watch_classes/json:out/classes:$android_jar" dev.mahit.tv.HandoffTest   # what plays, held places, who may take, the pairing host
  javac -cp "$watch_classes/json:out/classes:$android_jar" -d "$watch_classes" tools/OtherTvsTest.java
  java -cp "$watch_classes:$watch_classes/json:out/classes:$android_jar" dev.mahit.tv.OtherTvsTest   # Settings > Other TVs: typing a code, Forget, the plain HTTP
  javac -cp "$watch_classes/json:out/classes:$android_jar" -d "$watch_classes" tools/KeyKindTest.java
  java -cp "$watch_classes:$watch_classes/json:out/classes:$android_jar" dev.mahit.tv.KeyKindTest   # keys and links sent from a phone
  java -cp "$watch_classes:$watch_classes/json:out/classes:$android_jar" dev.mahit.tv.HistoryTest   # imported watch history
  java -cp "$watch_classes:$watch_classes/json:out/classes:$android_jar" dev.mahit.tv.InsightTest   # InSight: the music credits
  javac -cp "$watch_classes/json:out/classes:$android_jar" -d "$watch_classes" tools/McpTest.java tools/WellyBrainTest.java tools/WellyMemoryTest.java tools/TasteTest.java tools/SeasonsTest.java tools/ForYouTest.java tools/WellyPicksTest.java tools/WellyWordsTest.java
  java -cp "$watch_classes:$watch_classes/json:out/classes:$android_jar" dev.mahit.tv.WellyMemoryTest   # what Welly keeps, refuses and learns
  java -cp "$watch_classes:$watch_classes/json:out/classes:$android_jar" dev.mahit.tv.TasteTest   # what the diary adds up to
  java -cp "$watch_classes:$watch_classes/json:out/classes:$android_jar" dev.mahit.tv.SeasonsTest   # the season, the order of preference, whose turn
  java -cp "$watch_classes:$watch_classes/json:out/classes:$android_jar" dev.mahit.tv.ForYouTest   # what TMDB is asked for titles by season and taste
  java -cp "$watch_classes:$watch_classes/json:out/classes:$android_jar" dev.mahit.tv.WellyWordsTest   # plain requests understood without an AI
  java -cp "$watch_classes:$watch_classes/json:out/classes:$android_jar" dev.mahit.tv.WellyPicksTest   # which picks come first, and why
  java -cp "$watch_classes:$watch_classes/json:out/classes:$android_jar" dev.mahit.tv.WellyBrainTest   # who thinks online, what leaves the TV
  java -cp "$watch_classes:$watch_classes/json:out/classes:$android_jar" dev.mahit.tv.McpTest   # Claude's MCP: eras, tiers, pairing, finding settings
  python3 tools/test_public_build.py   # nothing of one household in the repository
  python3 tools/test_settings_catalog.py   # every Settings row has a key Claude can use
  python3 tools/test_mcp_coverage.py   # every part of the app has an MCP tool, every tool is mapped
  python3 tools/mcp_evals/run.py --check   # the 60 eval tasks name tools and keys that exist
  python3 tools/mcp_smoke.py --self-test
  python3 tools/make_mcpb.py   # the Claude Desktop extension packs
  bash tools/test-remote.sh
  bash tools/test-order.sh
fi

if [ "$what" = all ] || [ "$what" = web ]; then
  # The browser tests' and the generic LG and Samsung packages land where your own build leaves yours (with your city
  # and TMDB key): keep yours and put them back afterwards, so the next install isn't one of those.
  kept="$(mktemp -d)"
  for p in $packages; do if [ -f "$p" ]; then cp "$p" "$kept/"; fi; done
  restore_packages=true
  python3 tools/test_merge_i18n.py
  python3 tools/test_tv_mcp.py
  python3 tools/card.py --self-test
  python3 tools/check_tv.py --self-test
  python3 tools/import_history.py --self-test
  python3 tools/translate.py --check
  node tools/test_welly_bot.js
  node tools/web-welly-words-test.js   # the LG and Samsung Welly: plain requests, secrets, the veil, who may use Gemini
  node tools/web-handoff-test.js   # Continue on any TV, the web's crypto: sealed boxes and SPAKE2 as the Java
  node tools/web-devices-test.js   # the LG and Samsung Home tab: makers, rooms, words
  node tools/wallpaper-web-test.js
  node tools/wallpaper-pref-test.js
  node tools/wallpaper-policy-test.js
  node tools/aerial-video-web-test.js
  node tools/home-background-test.js
  node tools/home-background-dom-test.js
  node tools/web-keys-test.js   # H (Dock / Recent Apps), S (screensaver), + and − (volume HUD), one Inputs tile
  node tools/web-sound-test.js  # the interface sounds: tick, knock, select, sheets, the hold's tension, the setting
  node tools/web-layout-test.js   # moving apps: the board and folder names, as AppLayoutTest
  node tools/web-move-test.js     # moving apps in the browser: hold, Back, a new folder, kept after a reload
  node tools/web-island-test.js   # the dynamic dot: dot, bubble, pill; opens without overlapping; goes when paused

  python3 webos/build.py --generic
  python3 tizen/build.py --generic
  # Releases are --generic: never the owner's Memoji, family photos, names, addresses or keys.
  python3 tools/test_public_build.py Welly-tizen.wgt

  # webOS 3 and Tizen 3 run a Chromium from 2015 to 2017: web/ has to be ES5, in syntax...
  for f in web/*.js webos/service/*.js; do npx --yes acorn@8.14.0 --ecma5 --silent "$f"; done
  # ...and in what it calls. These parse fine but don't exist there (wrap a feature check in try, as strings.js does).
  if grep -nE '\.(includes|startsWith|endsWith|padStart|padEnd|repeat|find|findIndex|closest)\(|Object\.(assign|entries|values)\(|Array\.from\(|\bPromise\b|\bfetch\(|new (Map|Set|WeakMap)\b' web/*.js; then
    echo "web/ calls something older TVs don't have (above)." >&2
    exit 1
  fi
  # Nor do they have CSS custom properties, grid or backdrop-filter (home.css says why).
  if grep -nE '(^|[{;])[[:space:]]*(--[a-zA-Z-]+[[:space:]]*:|[a-z-]+[[:space:]]*:[^;{}]*var\(|display[[:space:]]*:[[:space:]]*(inline-)?grid([^a-z-]|$)|grid-[a-z-]+[[:space:]]*:|(-webkit-)?backdrop-filter[[:space:]]*:)' web/*.css; then
    echo "web/ uses CSS older TVs don't have (above)." >&2
    exit 1
  fi
  # On screen it's Welly: code and catalogues merged from upstream bring the old names back.
  if grep -nE 'trf?\("[^"]*(Free My TV|mahitTV)|setContentDescription\("(Free My TV|mahitTV)|(Free My TV|mahitTV)</' app/src/dev/mahit/tv/*.java; then
    echo "On-screen text says an old name (above): it's Welly here." >&2
    exit 1
  fi
  if grep -lE 'Free My TV|mahitTV' app/assets/i18n/*.json; then
    echo "A catalogue says an old name (above): python3 tools/merge_i18n.py rebrands them." >&2
    exit 1
  fi
fi

echo "All checks passed."
