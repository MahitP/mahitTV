# Settings and extras

<!-- Moved from the README when Welly became its own project (WELLY-PLAN.md phase 5). -->

The first values come from `config.properties`, created by the first build (Google TV, LG and Samsung use the same file). Most of them can also be changed on the TV, in *Welly* → *Settings*, and the TV's choice wins:

| Key | What it does | Default |
|---|---|---|
| `tmdb_key` | Your free TMDB key, for the picks | empty |
| `tmdb_region` | Your country (two letters): which titles are on which app | `US` |
| `watchmode_key` | Optional, free [Watchmode](https://api.watchmode.com/) key: a pick opens the title's page in its app. On Google TV and Android TV you can also send it from your phone | empty |
| `plex_url` and `plex_token` | Optional, your Plex server's `plex.direct` address and token: its newest titles join the picks and open on their page | empty |
| `youtube_channels` | Optional, YouTube channel ids separated by commas (`UC…`): the YouTube tile's Top Shelf shows each one's newest video, from its public feed. Empty: a built-in list of popular channels | Empty |
| `trakt_client_id` | Optional: the Client ID of your own free [Trakt](https://trakt.tv/oauth/applications) API app. Settings > Picks then gets a Trakt row to sign in with a code, and the picks start with what you're in the middle of, bring in your watchlist and leave out what you've watched. Google TV only | empty |
| `home_assistant_url`, `home_assistant_entities` | Optional: buttons for your own [Home Assistant](#home-assistant-buttons-optional) in Control Center (Google TV only; the token goes from the computer, not in here) | empty |
| `latitude`, `longitude` | Your city, for the weather and the sunset | New York |
| `city` | The name on the weather card | `Weather` |
| `hide_animation` | Leave cartoons and anime out of the picks; *Cartoons and anime* in Settings (under *Picks* on Google TV) changes it on the TV | `false` |
| `open_in_stremio` | A pick opens on its page in [Stremio](https://www.stremio.com/) when the Stremio app is on the TV, instead of in the app it streams on. The picks stay the same: only from the TV's own apps. Google TV only | `false` |
| `language` | `auto` (follows the TV), or a language with a [translation](how-it-works.md#translations) (`en`, `pt`, `es`, `de`, `ru`, `fr`, `ja`…) | `auto` |
| `show_crypto` | Show Binance crypto prices on home and screensaver | `true` |
| `currency` | Crypto prices in `USD`, `EUR`, `BRL`… | `USD` |
| `temperature` | `C`, `F` or `auto` | `auto` |
| `theme` | `auto` (dark from sunset to sunrise), `light` or `dark` | `auto` |
| `disable_assistant` | Also turn off Google Assistant | `false` |
| `screensaver` | `false` keeps the TV's own screensaver: Welly then changes only the home screen and the promo apps (Google TV) | `true` |
| `hide_services` | Streaming services to leave out of the picks even when their app is on the TV (`netflix`, `prime`, `disney`…), comma separated; for apps the TV ships that you don't subscribe to. On Google TV and Android TV, a service that TMDB lists in your country under the same name as an app on the TV also appears in *Picks from*, off until you switch it on. It is where the switches in Settings › Picks › Picks from start; what you switch on the TV wins. Google TV only | empty |
| `hide_apps` | Apps to leave out of the shelf, All Apps and the picks, by id or name (part of it), comma separated; for apps the TV ships that can't be uninstalled, like Samsung's built-in Netflix. LG and Samsung only | empty |
| `shelf_apps` | The shelf's apps in this order, by id or name (part of it), comma separated; changing it wins once over the shelf picked on the TV. On Samsung, a whole app id also brings an app the TV leaves out of its list, like one installed in Developer Mode. LG and Samsung only | empty |
| `drawer_first` | `true` opens the home screen with the drawer already out (apps in the middle, inputs, weather and prices below), so nothing has to be scrolled to reach the inputs; Back closes it to the full page. For a TV whose streaming apps live on a box, where the picks stay empty. LG and Samsung only | `false` |
| `immich_server` | Optional: your [Immich](https://immich.app) server: [your own photos](#from-an-immich-server) come from it, on each TV you send its key to (with `tools/send_key.py`, never here). Google TV only | empty |
| `open_picks_in` | Where a pick opens: `apps` (the streaming app that has it) or `nuvio` (its page in Nuvio, when the TV has it); Settings changes it on the TV. LG only (Samsung passes no link yet) | `apps` |

Changed something? Run `./build.sh` and install again. Keep `welly.keystore`: updates are signed with it.

## The TMDB key

Free, and it takes two minutes: create an account at [themoviedb.org](https://www.themoviedb.org/signup), then open [Settings → API](https://www.themoviedb.org/settings/api) and request a developer key. Paste the *API Read Access Token* (or the *API Key*) after `tmdb_key=`. It's your key: `config.properties` stays out of git.

On Google TV and Android TV you can also add it on the TV, which the APK from the releases needs: *Settings › Location & Media › TMDB Key*
shows a QR code. Scan it with your phone (on the same Wi-Fi), paste the key and send it; the TV checks it with TMDB and
keeps it. The code works once, for 5 minutes, and only while it's on screen. The phone's page is plain HTTP on your own
Wi-Fi: on a network you don't trust (a hotel's), type the key instead. No phone at hand? *Type it with the remote*: the
short *API Key* (32 characters) is the easier one to type. A key added on the TV wins over the one in `config.properties`,
and *Remove the key* goes back to it.

On LG and Samsung you can also type it on the TV, in *Settings › Location & Media › TMDB Key*: the short *API Key* (32 characters) is the easier one to type with the remote. TMDB checks it before it's saved, it stays on the TV, and it wins over the one in `config.properties` (*Remove the key* goes back to that one).

## Opening a title, not just its app (optional)

With a free [Watchmode](https://api.watchmode.com/) key (*Settings* → *Watchmode key* on Google TV and Android TV: a QR code for your phone, or typed, as for the TMDB key; or `watchmode_key=` in `config.properties`, and the TV's wins), a pick opens its own page in the streaming app instead of the app's home. The free plan (2,500 credits a month) is enough: each title costs two requests the first time and is remembered after that. It works where the app takes the title's web address (tested: Prime Video, JioHotstar, Netflix and Disney+); where it doesn't, the pick just opens the app, as without a key.

## Home Assistant buttons (optional)

On Google TV and Android TV, Control Center can hold cards for your own [Home Assistant](https://www.home-assistant.io/): a light, a scene for movie night, a fan, the AC. Welly controls them too ("make it cooler", "turn on the lamp"), and Matter devices join the same way, through Home Assistant's Matter integration. In `config.properties`:

```properties
home_assistant_url=http://homeassistant.local:8123
home_assistant_entities=light.living_room, scene.movie_night, switch.fan, climate.bedroom
```

Build and install again, then send the token from the computer, a long-lived access token (in Home Assistant: your profile → Security → Long-lived access tokens):

```bash
python3 tools/send_key.py 192.168.1.50 home_assistant_token
```

It asks for the token without showing it, checks it with your server, lists what each entity becomes, sends it over adb into the app's private files, and asks the TV whether it arrived (Android 9 and newer). It never goes into the APK or `config.properties`, since any app on the TV can read an installed APK, and a Home Assistant token reaches every service, locks included. A Home Assistant user of its own that isn't an administrator is still safest. `--remove` takes it off the TV again.

Once the token is there, Control Center has one card per entity (up to 8, in your order), with its name and state from Home Assistant, read each time it opens. OK toggles a light, switch, fan or cover, turns the AC (a `climate` entity) off or back on, turns on a scene or script, runs an automation or presses a button; one that is on is lit. The AC's card shows the room's temperature and the one set; Welly's `home` tool makes it warmer or cooler, sets a temperature or a mode (cool, heat, auto, dry, fan only). Locks and alarms are never offered, since anyone in the room can press a TV remote, and covers only when they shade a window (awning, blind, curtain, shade or shutter): not garage doors, gates or doors, nor a cover without a class, as many garage doors are. A script, scene, automation or button runs whatever it's set to do, so don't list one that unlocks a door, opens the garage or turns off an alarm: the same promise as no locks. The address can be `http://` only on your own network (a private address like `192.168.1.20`, or a `.local`, `.lan` or `.home.arpa` name); anything else needs `https://`, and redirects aren't followed.

**The doorbell.** With *Settings* → *System* → *Phone Remote* on, Home Assistant can ring the TV: a card with your doorbell camera's snapshot pops up over whatever is playing, with a chime (OK or Back closes it; it goes by itself after a minute). Use the Phone Remote address the TV shows, with `/doorbell` after it, in a `rest_command` and call it from your doorbell's automation:

```yaml
rest_command:
  tv_doorbell:
    url: "http://192.168.1.50:<port>/<the secret>/doorbell"   # the Phone Remote address, then /doorbell
    method: POST
    content_type: "application/json"
    payload: '{"camera": "camera.front_door", "message": "Someone is at the door"}'
```

Both fields are optional (without a camera the card shows a bell). The snapshot comes from Home Assistant with the token you sent; only `camera.<id>` names are taken.

## Move to another TV (optional)

With two or more Welly TVs at home, Welly can carry on what's playing on another one: "move this to the bedroom" pauses here, opens the same app there and jumps to the same point (where the app keeps a resume link or lets Now Playing seek). Turn on *Phone Remote* on the other TV, then tell this one where it is, with the address that TV shows:

```bash
python3 tools/send_key.py 192.168.1.50 move_to
```

and give it as `Bedroom=http://192.168.1.51:7070/<secret>` (more TVs separated by `;`). It goes only to addresses on your home network. *Now Playing widget* needs to be on on both TVs (this one to see what's playing, the other to jump to the point).

## Your own photos (optional)

On Google TV and Android TV, with the TV connected over adb (see *Install*), send photos or whole folders from your computer:

```bash
python3 tools/photos.py <TV IP> beach.jpg hills.jpg Holidays/
```

They land in the app's own folder on the TV (no permission needed); on Android 11, which keeps adb out of other apps' folders, they go through Welly itself. The next time the home screen, the screensaver or Welly's settings open, the app imports each one: turned upright, cropped to 16:9, resized for the TV and saved without its GPS and other tags; what was sent is then deleted. The screensaver shows them in the order you sent them, instead of the picks' photos; without a TMDB key, one of them is the home screen's background, a new one every hour. *Settings* → *My Photos*: the arrows turn them on or off, OK removes them. Up to 100; JPEG, PNG and WebP, and HEIC on Android 9 and newer.

### As Clock Scenes

A photo can also become a Clock Scene, with the clock behind what's in front, as in the built-in ones. A depth model
on your computer (Depth Anything V2 Small, Apache-2.0: 99 MB, downloaded once from Hugging Face into
`~/.welly/models` and checked against its checksum) tells near from far, and the photo goes nowhere but the TV.
It needs onnxruntime, numpy, Pillow and certifi, once:

```bash
python3 -m venv ~/.welly/scene-venv && ~/.welly/scene-venv/bin/pip install onnxruntime numpy pillow certifi
```

```bash
~/.welly/scene-venv/bin/python tools/scene.py <TV IP> lake.jpg
```

Landscapes work best: everything but the sky becomes the cut-out, and the clock goes where the skyline covers about the
bottom third of its digits (dark where the picture is bright). `--preview` only makes it
(`out/scenes/<name>/preview.jpg` shows where the clock landed), `--name "Lake Tahoe"` names it, `--clock-top 110` moves
the clock (1/540s of the height, 60 to 220), and `--clear` takes every scene you sent off the TV. Sent scenes join the
others on the TV tab and in the Nature Clock screensaver once the home screen opens.

### From an Immich server

With an [Immich](https://immich.app) server, the TV can fetch them by itself. In `config.properties`, set `immich_server` to its address (`http://192.168.1.20:2283` on your network, or its `https://` address), then build and install again. Then make a key in Immich → *Account Settings* → *API Keys* (`asset.read`, `asset.view`, `asset.download` and `album.read` are enough) and send it to each TV that should show your photos (Android 9 and newer):

```bash
python3 tools/send_key.py <TV IP> immich_api_key
```

It asks for the key without showing it, checks it with your server (a search, a preview and an original, as the TV does), puts it in the app's private storage on the TV over adb, and asks the TV whether it arrived. It never goes into the APK, which any app on the TV can read, nor into `config.properties`; `--remove` takes it off the TV. A TV without the key keeps *My Photos* as above.

Every 6 hours, when the home screen opens, a new random choice of up to 40 photos comes in (at least 1080 pixels on their short side), one at a time, through the same import. Nothing goes before something new has come: at 100 the oldest of Immich's make room, and the photos you sent with `tools/photos.py` always stay. *Settings* → *My Photos* then chooses where they come from: *Default* (none of yours: the picks' photos), *Immich: all photos* or one of its albums; after a change, the previous ones go as the new ones arrive. TVs with little memory or a 720p screen take Immich's preview of each photo instead of the original.

A server given as `http://` must be on your own network (a private address like `192.168.1.20`, or a `.local`, `.lan` or `.home.arpa` name; the build stops otherwise), and only its address may be reached without HTTPS; anything else needs `https://` (over Tailscale, the server's `https://<machine>.<tailnet>.ts.net` address, which Tailscale can serve with a certificate). The app never follows a redirect from it, so the key only goes to that address.

## Your Plex library (optional)

Set `plex_url` and `plex_token` in `config.properties`, and one of the newest movies and one of the newest shows of your Plex server (another one each time the list is made, a few times a day, among the latest 8 of each kind) join the picks, with their own poster and backdrop, tagged "Plex". A tab shows at most one. Selecting one opens the title's page in the Plex app. If the server can't be reached when the list is made, its titles are left out.

This is for Google TV and Android TV, and it needs the TMDB key and at least one streaming app on the TV: without those no picks come at all, Plex included.

- **`plex_url`** is the server's own `plex.direct` address, which has a valid certificate (the TV checks it as for any site; plain `http` and any other address are ignored, so a typo never sends your token anywhere). It looks like `https://192-168-1-20.0123456789abcdef0123456789abcdef.plex.direct:32400`: your server's local IP with dashes, then its id. Open any item in Plex's web app, *Get Info → View XML*, and the address bar has it, before `/library/...`.
- **`plex_token`** is on the same address, after `X-Plex-Token=`. It gives access to your Plex account, and any app on the TV can read the APK it is built into, so use the token of a Plex Home *managed user* with access to your libraries, not your own, and never commit it.

The TV talks to your server directly on your network. If the server can't be reached, the other picks load as usual.

## Run the TV from Claude (optional)

Claude (Claude Code or Claude Desktop) can run the TV for you: find and change any of Welly's settings by name ("make the clock colour match the photo"), play and pause, open apps and inputs, set the volume, brightness, sleep timer and reminders, tidy the Dock, turn on the lights, send photos from your Mac, and show you the TV in a remote card. Google TV and Android TV only.

1. On the TV: *Settings* → *System* → *Connect Claude* → *Allow Claude* (only the manager's profile can turn it on).
2. On your Mac, in Terminal: `python3 tools/tv_mcp.py pair`. It finds the TV, and you type the code that *Pair a Computer* shows on the TV (valid 2 minutes). The computer's own key goes in your Keychain: no address or key to copy.
3. Add it to Claude Code: `claude mcp add welly -- python3 /full/path/to/tools/tv_mcp.py`. For Claude Desktop, `python3 tools/make_mcpb.py` makes `out/welly.mcpb`: double-click it. `python3 tools/tv_mcp.py --check` lists what the TV offers.

On the TV, each paired computer has its own page under *Connect Claude*: *Full Access*, *Full Access and Developer Tools* (screenshots, key presses, logs) or *Read Only*, and *Forget This Computer*. *Claude's Activity* lists what was changed. When Claude does something, it shows in the dynamic dot for a minute; OK there pauses it for 10 minutes. Passcodes, keys and the switch back to the original home screen are never changed from a computer: Claude can only open those on the TV for you. The TV answers only computers on your home network. Nothing leaves your network.

Before Connect Claude, Phone Remote's address was the way in (`WELLY_URL=<that address> python3 tools/tv_mcp.py`). It still works with Welly's own tools. The address is a key: keep it out of chats and repositories.

