# Installing Welly

<!-- Moved from the README when Welly became its own project (WELLY-PLAN.md phase 5). -->

## Google TV and Android TV

About ten minutes. You need a Google TV or Android TV (Android 8 or newer) and a computer on the same Wi-Fi. The APK goes on the TV, not on your phone (on a phone, the settings say so and nothing switches).

### The easy way: an AI assistant

1. **On the TV**, turn on developer mode: Settings → System → About → press *Android TV OS build* 7 times. Then Settings → System → Developer options → turn on **USB debugging**. Write down the TV's IP address (Settings → Network & Internet).
2. **On your computer**, open an AI coding assistant ([Claude Code](https://claude.com/claude-code), Codex or Antigravity) and say:
   > Install Welly (github.com/MahitP/wellyTV) on my TV at 192.168.1.50. I live in Lisbon.

   It downloads the code, installs the tools it needs, builds the app and puts it on your TV, and asks before anything important. Swap in your TV's IP and your city.
3. **On the TV**, open *Welly* → *Home Screen* → *Welly*. That's when the TV asks *Allow USB debugging?* for Welly: tick *Always allow* and accept.

### The ready APK

No tools to install besides adb. The APK on the [latest release](https://github.com/MahitP/wellyTV/releases/latest) has no TMDB key: add yours on the TV for the picks (*Settings › Location & Media › TMDB Key*, [how](settings.md#the-tmdb-key)). It takes your city from the TV's time zone (change it in *Settings* → *City*).

If you built Welly yourself before, switch back to *Original* and uninstall it first: your build and the release are signed with different keys.

1. **On the TV**, do step 1 above.
2. **On your computer**, download `Welly.apk` from the release and install it:
   ```bash
   adb connect 192.168.1.50:5555
   adb install -r Welly.apk
   ```
   On Android 14, Google Play Protect may hold the install with *Risky app blocked*: choose *More details* → *Install anyway*.

   Install it with adb like this, not by opening the APK on the TV: from a file manager or a browser, Play Protect can refuse it outright with *App blocked to protect your device* (in some countries it blocks sideloaded apps that have an accessibility service or a notification listener, which Welly uses for the remote's buttons and Now Playing; #378).

   On TCL TVs, also let it run in the background (TCL blocks it by default, and the switch never starts). An uninstall takes the permission back, so run it again after every new install:
   ```bash
   adb shell "appops set dev.mahit.tv AUTO_START allow || appops set dev.mahit.tv APP_AUTO_START allow"
   ```
3. **On the TV**, do step 3 above.

For the picks, add your TMDB key in *Settings › Location & Media › TMDB Key* (below).

**Updates come to the TV.** Once a week the APK from the release looks for a newer release and downloads it; the home screen then says so once, and *Settings* → *Updates* (the last row) installs it through Android's installer, which asks first (and, the first time, asks to allow Welly to install apps). OK on *Updates* also checks right away. The download must come from this repository's releases, match the size and SHA-256 GitHub lists, be newer, and be signed with the project's key. A build you made yourself checks only when you press *Updates*, and only says when a new version is out: build it again to update.

### The manual way

1. **On the TV**, do step 1 above.
2. **Tools:** a JDK (17+), the Android SDK command-line tools (build-tools 34, platform android-34) and adb. On a Mac:
   ```bash
   brew install --cask temurin android-commandlinetools android-platform-tools
   sdkmanager "build-tools;34.0.0" "platforms;android-34"
   ```
   On Linux, get OpenJDK 17, Android's command-line tools and adb from your package manager, then run the same `sdkmanager` line. On Windows, use Git Bash (which Claude Code uses there) or WSL.
3. **Build:**
   ```bash
   ./build.sh
   ```
   The first run creates `config.properties`. Set your city and your [TMDB key](settings.md#the-tmdb-key) there, then run it again.
4. **Install:**
   ```bash
   adb connect 192.168.1.50:5555
   adb install -r Welly.apk
   ```
   If the install seems stuck, look at the TV: on Android 14, Google Play Protect may hold it with *Risky app blocked* ("built for an older version of Android"), since Welly targets Android 13. Choose *More details* → *Install anyway*. Updates don't ask again.

   Chromecast with Google TV on Android 14 keeps port 5555 closed even with USB debugging on: turn on *Wireless debugging* (Developer options), pair with `adb pair <address:port> <code>`, then run `adb tcpip 5555` over that connection. Port 5555 closes again at every restart, so after one, *Original*, the watchdog and the boot check can't reach ADB until you run `adb tcpip 5555` again (the pairing stays).

   On TCL TVs, also let it run in the background (TCL blocks it by default, and the switch never starts). An uninstall takes the permission back, so run it again after every new install:
   ```bash
   adb shell "appops set dev.mahit.tv AUTO_START allow || appops set dev.mahit.tv APP_AUTO_START allow"
   ```
5. **On the TV**, open *Welly* → *Home Screen* → *Welly*. The TV asks *Allow USB debugging?* once more, now for Welly itself: tick *Always allow* and accept. (Run `adb disconnect 192.168.1.50:5555` first: on Android 8 to 10 the TV can hand that answer to a computer that's still connected.)

   On some TCL TVs (Android 11, Realtek), a second background killer, TGuard, can stop the switch while it measures the original home screen: the settings screen closes and the TV's own home screen stays. Android runs the switch again by itself within a minute or two; then press Home: Welly opening means it went through.


## LG TVs (webOS)

The same home screen as an LG app: the picks, the glass Dock with your apps, Control Center with the inputs, weather and prices, day and night, Settings and the shelf editor. It installs through LG's own Developer Mode, with nothing rooted or changed on the TV. LG's home screen stays where it is, and Welly is one press of a number key away (or in LG's app list, on remotes without them).

You need an LG TV (webOS 3 or newer) and a computer on the same Wi-Fi, with Python 3.

1. **On the TV**, open the LG Content Store and install **Developer Mode**. Sign in with a free [LG developer account](https://webostv.developer.lge.com), turn on **Dev Mode Status** (the TV restarts), then turn on **Key Server**. Write down the IP address and the passphrase it shows.
2. **On your computer**, get the code and build. `config.properties` works as for Google TV (your city, your [TMDB key](settings.md#the-tmdb-key)):
   ```bash
   git clone https://github.com/MahitP/wellyTV && cd wellyTV
   python3 webos/build.py
   ```
3. **Install.** The first time, it asks for the TV's passphrase; updates don't. On a TV that isn't 4K, it puts the app in at 1280 × 720, the size those TVs draw apps at:
   ```bash
   python3 webos/install.py 192.168.1.50
   ```
4. **On the TV**, while Welly is open, hold a number key on the remote. From then on, that key opens it from anywhere. On a remote without number keys, open it from LG's app list on the home screen, like any other app.

With an AI assistant, say *"Install Welly (github.com/MahitP/wellyTV) on my LG TV at 192.168.1.50. I live in Lisbon."* It builds the app and hands you the install command, so you type the passphrase yourself.

With the [webOS Homebrew Channel](https://github.com/webosbrew/webos-homebrew-channel), you can skip the computer: add the repository `https://tv.mahit.dev/webos/apps.json` in the Channel's settings, and Welly shows up in its list. That's the release build: it takes the city from the TV's time zone (change it in *Settings* → *City*), and for the picks you type your [TMDB key](settings.md#the-tmdb-key) in *Settings › Location & Media › TMDB Key*. If you installed your own build, don't update it from there, or the release replaces it. On some LG TVs that aren't 4K, that build fills only the top-left part of the screen: `install.py` puts it in at the right size there.

On webOS 6 and newer, LG doesn't let apps installed through Developer Mode see which apps the TV has. Welly then shows the well-known ones it finds (Netflix, YouTube, Prime Video, Disney+, Apple TV, Plex and more) and asks the TV, once, for the access LG's phone app uses: a message on the TV asks whether to allow Welly. Allow it, and from the next start all your apps show, with their icons.

Older LG TVs (webOS 3) don't let Welly see their apps at all, so the shelf stays empty. There your computer asks the TV instead (the TV asks once whether to allow it), and the list and icons are built into the app. Run it again after installing new apps on the TV:
```bash
python3 webos/apps.py 192.168.1.50 && python3 webos/build.py && python3 webos/install.py 192.168.1.50
```

Developer Mode lasts about 40 days: open the Developer Mode app now and then and press **EXTEND**. To remove Welly, run `python3 webos/install.py 192.168.1.50 --uninstall`.

## Samsung TVs (Tizen)

The same home screen as a Samsung app, with everything the LG one has: the picks, the Dock, Control Center with the inputs, the weather and the prices, day and night, and its own settings. It installs through Samsung's own Developer Mode, with nothing rooted or changed on the TV, and Samsung's home screen stays where it is.

You need a Samsung TV on Tizen, from 2015 or newer, and a computer on the same Wi-Fi (a 2015 UE48JU6100 on Tizen 2.3 was reported working, #317, while a 2016 Full HD UE49K5670 refuses developer installs altogether, with `failed[118]` even from Samsung's own `tizen install`, #349: on a 2016 UE49KU6640 and a UN49KU6400 the same answer was a copy left by an earlier failed install, which `python3 tizen/install.py <IP> --uninstall` removed (sign with a Tizen certificate there: a Samsung one kept getting it on the KU6400); Orsay models can't run it, but a Google TV streamer on HDMI can). 2015 and 2016 TVs can't run TizenBrew, so on those build it yourself (below); TV Settings isn't in Control Center there, since apps can't open the TV's settings, nor on 2017 and 2018 TVs (Tizen 3 and 4), which freeze trying (#257); the remote's own Settings button works on all of them.

1. **On the TV**, open **Apps** and type `1 2 3 4 5` on the remote. Turn **Developer mode** on, type your computer's IP address in **Host PC IP**, and restart the TV.
2. **On your computer**, download [TizenBrew Installer](https://github.com/reisxd/TizenBrewInstaller/releases/latest), the community's installer for Samsung TVs, open it and connect to your TV.
3. **Install from GitHub:** type `MahitP/wellyTV`. On 2023 and newer TVs it asks you to sign in to your Samsung account once, to sign the app for your TV.
4. **Straight to it:** in the TV's settings, under Start Screen Options, turn on **Autorun Last App**: the TV turns on into Welly (tested on a 2017 TV; 2019 and 2020 TVs don't reopen it, #356). There, move Welly to the first place in the Home bar, so it's one press away.

This build takes your city from the TV's time zone (change it in *Settings* → *City*), and for the trending picks you type your [TMDB key](settings.md#the-tmdb-key) in *Settings › Location & Media › TMDB Key*. To build it with your own `config.properties` instead, open the folder in Claude Code and say *"Install Welly on my Samsung TV at 192.168.1.50. I live in Lisbon."* It sets up Samsung's tools, and on 2023 and newer TVs you sign in to your Samsung account in the browser to make the certificate. Your signed build installs with `python3 tizen/install.py 192.168.1.50`, which needs only Python: no Tizen Studio, and no Rosetta on Apple Silicon Macs.


## Fire TV

On Fire TV (Fire OS 7 and newer), Amazon's launcher keeps the Home button, so Welly takes it back through a small
accessibility service: when Amazon's home screen comes up, Welly's comes to the front. Nothing of Amazon's is turned
off, and *Original* gives Home back. Install the APK as above, then turn the service on in the TV's *Settings* >
*Accessibility* > *Welly* (a Fire OS update can turn it off again). The 2016 Fire TV Stick (Fire OS 5) is too old.

## Going back

On the TV: *Welly* → *Home Screen* → *Original*. The factory home screen, screensaver and every app come back exactly as they were. If the new home screen ever crashes three times in five minutes, it switches back by itself.

To remove it for good, switch to *Original* first, then uninstall *Welly* (Settings → Apps). Uninstalled it while it was on? Install it again and pick *Original*: the list of what it turned off is kept in the TV's settings, so everything comes back.


## Any TV

Welly runs on Google TV and Android TV: TCL, Sony, Hisense, Philips, Xiaomi, Vestel-made TVs (F&U), KTC-made TVs (NextStar) and more, plus streamers like Chromecast with Google TV, the Google TV Streamer, onn 4K, the Xiaomi Mi TV Stick and NVIDIA Shield, and projectors like the Wanbo T2 Ultra. And on [LG](install.md#lg-tvs-webos) and [Samsung](install.md#samsung-tvs-tizen) TVs, as an app.

**Huawei TVs (HarmonyOS) and the Kalley 43G200:** there Welly stays an app you open. After the switch, one of each didn't start again (the Huawei came back only with a factory reset), so the switch refuses on them, and one already switched by an older version goes back to *Original* by itself. On Fire TV, see [above](#fire-tv).

**Any other TV:** plug a Google TV streamer into HDMI and free that one. Same steps, same home screen.

**A different brand or model:** ask Claude. Welly is made to be adapted by AI. Open the folder in Claude Code and say *"set it up for my Sony"*: it reads your TV, finds its home screen and its promo apps, updates the lists below and walks you through a test. [CLAUDE.md](../../CLAUDE.md) tells it how.

| What | Where |
|---|---|
| Apps to turn off | `DEBLOAT` in [`HomeMode.java`](../../app/src/dev/mahit/tv/HomeMode.java) |
| Apps never to touch | `PROTECTED` in the same file |
| Apps on the shelf | `SHELF` in [`HomeApps.java`](../../app/src/dev/mahit/tv/HomeApps.java) |
| Your brand's live TV app | `LIVE_TV_APPS` in the same file |

