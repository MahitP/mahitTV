<div align="center">

<img src="docs/assets/icon-512.png" width="112" alt="">

# Welly

**A calm, ad-free home for your TV, with an assistant that runs it.**

[Website](https://tv.mahit.dev) · [Install](#install) · [Try the demo](https://tv.mahit.dev/demo/)

<img src="docs/assets/screens/home.webp" width="880" alt="Welly's home screen: a Clock Scene of misty hills at sunrise with the time set behind them, and a glass Dock of apps">

</div>

## The home screen

Your apps on a glass Dock and nothing you didn't ask for: no ads, no sponsored rows. Above it, a Clock Scene that
changes with the time of day, the time set behind the hills. Rest on an app and its Top Shelf shows what's new there.

<img src="docs/assets/screens/top-shelf.webp" width="880" alt="The Top Shelf: a show's backdrop, its details and a Play button above the Dock">

## Welly, the assistant

Press the remote's mic and ask. Welly opens apps, finds something to watch, sets the volume or a sleep timer, dims the
lights, catches you up on a show and reminds you of things. It answers in a sentence and a few cards.

<img src="docs/assets/screens/welly.webp" width="880" alt="Welly answering 'Dim my room and pick a movie' with two light cards and a movie card">

## Your home

Your rooms, with every light and plug in them. Add Accessory finds Philips Hue, LIFX, WiZ, Shelly, WLED and TP-Link
Kasa on your Wi-Fi, asks which room, and you're done. No account. Home Assistant brings the rest, with the AC,
scenes and the doorbell camera, which pops up over whatever is playing. On LG and Samsung it finds Shelly, WLED and
Hue by their address.

<img src="docs/assets/screens/rooms.webp" width="880" alt="The Home tab: lights and plugs in three rooms, two lamps and a fan on, and an Add Accessory tile">

## Everyone's TV

Profiles with their own Dock, history and picks, passcodes you type with the arrows, App Lock, and Kids profiles that
show only the apps you allow, with a daily limit. Control Center is one press away.

<img src="docs/assets/screens/control-center-dark.webp" width="880" alt="Control Center in dark mode: now playing, Wi-Fi, Bluetooth, Dark Mode, sleep timer and volume">

## Claude on the TV

Pair Claude Code or Claude Desktop with the TV, and Claude can change any setting by name, play and pause, tidy the
Dock or show you the screen in a remote card. You choose what each computer may do, and nothing leaves your home
network.

<img src="docs/assets/screens/claude-remote.webp" width="640" alt="Claude's Remote card: the TV's screen, a round clickpad and a Find a Setting field">

Also: Settings in the style of tvOS, Lyrics for what's playing, Music Glow around the picture, screensavers (aerials,
your photos, Sleepy Welly), Recent Apps, widgets, 29 languages.

## Install

**Google TV and Android TV** (Android 8 or newer: TCL, Sony, Hisense, Xiaomi, Chromecast with Google TV, onn 4K,
NVIDIA Shield…). Turn on *USB debugging* on the TV, then ask an AI coding assistant on your computer:

> Install Welly (github.com/MahitP/wellyTV) on my TV at 192.168.1.50. I live in Lisbon.

Or install the APK from the [latest release](https://github.com/MahitP/wellyTV/releases/latest) with adb.
[All the steps](docs/guide/install.md#google-tv-and-android-tv).

**LG** (webOS 3 or newer) and **Samsung** (Tizen, 2015 or newer): the same home screen as an app, through the TV's
Developer Mode. [LG](docs/guide/install.md#lg-tvs-webos) · [Samsung](docs/guide/install.md#samsung-tvs-tizen)

<details>
<summary>Fire TV and other TVs</summary>

On Fire TV, Welly takes Home back from Amazon's launcher through a small accessibility service
([how](docs/guide/install.md#fire-tv)). On any other TV, plug a Google TV streamer into HDMI and install Welly there.
To adapt it to a new brand, open the folder in Claude Code and say *"set it up for my Sony"*:
[CLAUDE.md](CLAUDE.md) tells it how.

</details>

## Always reversible

*Welly* → *Home Screen* → *Original* brings back the TV's own home screen, screensaver and every app exactly as they
were. Nothing is uninstalled and nothing is rooted: promo apps are only turned off, and Wi-Fi, picture, sound and
inputs are never touched. If Welly ever crashes three times in five minutes, the TV switches back by itself.

## Privacy

No accounts, no analytics, no tracking. Welly talks to TMDB for the picks and Open-Meteo for the weather, and to other
services only when you turn on what needs them (your own Plex, Immich or Home Assistant, Trakt, headlines, scores).
What's playing, your history and your profiles stay on the TV, with one exception: with your own Gemini key, asking
Welly sends Google the question, what you told Welly, a few recent titles and a one-line guess at your taste, without names. Each profile can think on your Mac or on the
TV instead. [The short version](https://tv.mahit.dev/privacy.html), and [everything it talks to](docs/guide/how-it-works.md#privacy).

## More

- [Install, step by step](docs/guide/install.md): Google TV, LG, Samsung, Fire TV, going back
- [Settings and extras](docs/guide/settings.md): `config.properties`, TMDB, Home Assistant, photos, Plex, Claude
- [How it works](docs/guide/how-it-works.md): what it changes on the TV, the code, translations, privacy

## Credits

Welly started as a fork of [Free My TV](https://github.com/simbasjungles/free-my-tv) (MIT), and builds on
[tvOS Launcher](https://github.com/techgenius1/tvOS-Launcher), [CleanYourTV](https://github.com/Gathin23/cleanyourtv),
[couch-tv](https://github.com/Seagey/couch-tv) and others: see [NOTICE](NOTICE). Built with
[Claude Code](https://claude.com/claude-code). This product uses the TMDB API but is not endorsed or certified by
[TMDB](https://www.themoviedb.org/). Weather by [Open-Meteo.com](https://open-meteo.com/) (CC BY 4.0). Not affiliated
with Google, Apple, TCL, LG, Samsung or any streaming service; app names and logos belong to their owners.

## License

[MIT](LICENSE).
