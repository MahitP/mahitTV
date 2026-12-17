# The next features: the plan (2026-12-10)

The couch-tv report's items the owner asked for, in the order they're built. Each phase is one pull request that
passes `tools/check.sh`; Google TV (the TCL) first. LG and Samsung get a feature only where it's cheap and makes sense
there. Nothing here adds an outside service except Home Assistant, which is the person's own server.

| Phase | Item | What it is | Built on |
|---|---|---|---|
| 1 | #1 Kids mode | A `kids` profile role: the TV tab becomes one row of big posters for the shows a manager picked, and only allowed apps show or open; leaving needs the manager's arrow passcode | `ProfileManager`, `AppLock`'s file, `WatchLog`, TMDB posters |
| 2 | #4 Custom cards | Your own widgets (title, number, subtitle, picture, app or link) sent from a computer as JSON: at most 8, 64 KB, no HTML | `GlanceView` tiles, the photo inbox, `ToolServer` |
| 3 | #6 Doorbell, #7 AC, #13 Matter | A Home Assistant link: doorbell pop-up with the camera's picture over whatever plays, AC/thermostat tile and Welly tool, and Matter devices (through Home Assistant's own Matter server) as lights on the Home tab | `Secrets.HOME_ASSISTANT_TOKEN`, `lan_server`, `KeysOverlay` (the Reminders pop-up), `SmartHome.Bridge` |
| 4 | #10 Move to another TV | "Move this to the bedroom": pause here, open the same title on the other Welly, seek to where you were | `NowPlaying`, `WatchNext`'s intent links, the other TV's `ToolServer` |
| 5 | #8 Phone remote → DuoRemote | DuoRemote joins the repo, gains a Watch tab (Keep Watching + apps), haptics, swipe pad, and Move to TV | `PhoneRemote`'s endpoints |
| 6 | #5 Self-benchmarking | The home screen measures its own frames once a week and after updates; when they drop it turns on lite drawing and says so once; Settings can override | `FrameMetrics`, `Ui.LEGACY` |
| 7 | #9 Compatibility checker | `tools/check_tv.py <IP>`: read-only adb report, "safe / unsafe / why", before installing on someone's TV | `HomeMode.BRICKS`, the CLAUDE.md rules |
| 8 | #16 Watch-history import | Netflix's viewing-history CSV and YouTube's Takeout file become a taste profile Welly's picks use, and watched titles leave the picks | `WellyMemory`, `Recs` |
| 9 | #14 Right-to-left | Arabic and Hebrew: the home screen and Settings mirrored (arrows too), text right-to-left | every `drawText` through one helper |

**Status (2026-12-10): all nine phases built and merged** — PR 80 Kids mode, 81 Your Cards, 82 Home Assistant
(doorbell, AC, Matter), 83 Move to another TV, 84 DuoRemote, 85 self-benchmark, 86 `check_tv.py`, 87 history import,
88 Arabic and Hebrew. None of it has been run on the TV yet (PRs 72–88 aren't installed), and the Home Assistant parts
wait for a Home Assistant server.

#12 (more widgets) is already done: Commute (PR 79), Air Quality (Settings > Widgets > Air Quality) and football in
Scores (NFL, NCAA Football, Premier League, La Liga, Serie A, Bundesliga, Champions League, MLS).

## Phase notes

1. **Kids mode.** `config.properties`: role `kids`. A manager picks the shows (from the profile's watch history and
   the picks) and the apps in Settings > Profiles > Kids. On a kids profile: no Settings, no Welly app opening beyond
   the allowed list, the remote's app buttons and All Apps only open allowed apps. Leaving (Who's Watching?) asks for
   the manager's passcode.
2. **Custom cards.** `python3 tools/card.py <IP> cards.json` (or `POST /<secret>/tool/card` from Home Assistant or
   Claude). Each: `title`, `value`, `subtitle`, `image` (a file sent with it, never a URL the TV fetches), `open` (an
   app's package). Checked on the computer and again on the TV.
3. **Home Assistant.** `home_assistant_url` (through `lan_server`) and `home_assistant_climate`/`_doorbell`/`_lights`
   in `config.properties`; the token through `send_key.py` (already there). The doorbell: a Home Assistant automation
   calls the TV's `tool/doorbell` (Phone Remote's secret), the TV fetches the camera picture with its token and shows
   it over any app for 20 s. Matter: Home Assistant's Matter integration turns each device into a light or switch
   entity. A real Matter controller in the APK would need Google's Play services SDK or the CHIP stack, which this
   no-library app can't carry. Untested here: no doorbell, AC or Matter device in the house yet.
4. **Move.** The other TVs are the ones paired in Settings › System › Other TVs (`TvHome`, in place of the old Phone Remote address key). Welly's
   `move_to_tv` tool and a Control Center button. Without a Watch Next link the app opens on the other TV and Welly
   searches for the title there.
5. **DuoRemote.** Built with Xcode 27.2; checked in the iPhone Duo simulator.
6. **Self-benchmark.** `Window.addOnFrameMetricsAvailableListener` while the focus walks the Dock for 3 s; lite when
   more than 10 % of frames take over two frame times. `Prefs.performance`: `auto`, `full`, `lite`.
7. **Checker.** Pure Python, stdlib, read-only commands only; a self-test with fixture answers.
8. **History import.** `python3 tools/import_history.py <IP> NetflixViewingHistory.csv` (or `watch-history.json`).
   Titles stay on the TV in the profile's preferences, never sent anywhere but TMDB's search (title only).
9. **RTL.** `ar.json` and `he.json`, translated here. Google TV only; the web app keeps left-to-right.
