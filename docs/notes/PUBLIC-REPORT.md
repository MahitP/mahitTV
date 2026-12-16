# The public build: the evidence

What stood between Welly and a stranger's TV, how it was found, and what was done. Written 2026-12-16, with
[PUBLIC-PLAN.md](PUBLIC-PLAN.md). Web pages were read on 2026-12-15 and 16; rules change, so check the dated ones again
before a release.

## The answer

A stranger could install Welly 2.0.2, but a good part of it was one household's: a fixed floor plan with four fixed lights,
profiles and keys that only came from a build on a computer, and channel buttons that changed the brightness. That is
fixed in code and covered by tests. **No real accessory and no TV has run it yet**, so it isn't ready to release: the
last section lists what is left, and who has to do it.

## How it was checked

1. Every value in `Config` and every reader of `house.json`: can someone without a computer set it?
2. Every sentence in the app that names a computer, a script, a README or `config.properties`.
3. Every tracked file and every file in the `--generic` package, against one household's private values (addresses,
   names, keys, position). `tools/test_public_build.py` does this again on every pull request.
4. The makers' own documents, and the open-source clients that talk to the same devices.

## What made it one person's app

| Found | Why it mattered | Now |
|---|---|---|
| The Home tab was one floor plan, packed in every build | Another home has other rooms | Rooms and accessories the person adds; the plan moved to the git-ignored `personal/` |
| Only Kasa, by address, at build time | No way to add a light on the TV | Add Accessory: Hue, LIFX, WiZ, Shelly, WLED, Kasa, Home Assistant |
| On LG and Samsung the house was a simulation | Pressing a lamp did nothing | Real Hue (by HTTP), Shelly and WLED; the demo says it is one |
| Profiles only from `config.properties` | Everyone was "Me" | Settings › Profiles: add, rename, role, remove; setup asks who watches |
| Gemini, calendar and commute keys needed a computer | Welly's online brain couldn't be turned on at all | A one-time page for the phone, behind a QR code |
| Channel buttons always changed the brightness | People who watch channels lost them | A switch, off by default; the owner's build keeps it on |
| Guests could only change "the living room" of that house | Meant nothing elsewhere | The person's own living room, or none |
| Welly knew four lights by name | "Turn off the kitchen" failed | It reads the home's own rooms and names |
| A city, a position and sample addresses in notes and tests | Private, in a public repository | Replaced, and the test keeps them out |

Still needing a computer, on purpose: sending photos, Your Cards, imported history, Plex, Immich, Trakt and the Ollama
address. None is part of setup and the app works without them.

## What can be connected

| Maker | How | Google TV | LG, Samsung | Limits |
|---|---|---|---|---|
| Philips Hue | [API v2](https://developers.meethue.com/) by HTTPS; the bridge's certificate is remembered when paired | Yes | Older API by HTTP | One press on the bridge |
| LIFX | [LAN protocol](https://lan.developer.lifx.com/), UDP 56700 | Yes | No (UDP) | |
| WiZ | UDP 38899, as [pywizlight](https://github.com/sbidy/pywizlight) does | Yes | No (UDP) | The newest firmware only obeys its own app; Welly says so |
| WLED | [JSON API](https://kno.wled.ge/interfaces/json-api/) | Yes | Yes | |
| Shelly | Gen 1 and [Gen 2+](https://shelly-api-docs.shelly.cloud/) | Yes | Yes | Not with a password |
| TP-Link Kasa | TCP 9999 | Yes | No (TCP) | Newer firmware dropped it: through Home Assistant |
| Home Assistant | [Its own sign-in](https://contributors.home-assistant.io/core/internals/auth-api) on the phone, by QR code | Yes | No | Lights and switches; never locks, alarms or garage doors |

Home Assistant also covers Matter, Zigbee and Z-Wave. Matter straight on the TV would need a certified stack.

Why lights and plugs first: about a quarter of the people asked have smart bulbs or hubs (24.4 %) and smart plugs (23.4 %), by a
[2026 survey](https://www.reviews.org/home-security/most-popular-smart-home-device-statistics/). Apple's Home app puts rooms and favourites in tiles, and its
[Add Accessory](https://support.apple.com/en-us/104998) is find, pick a room, name. Welly follows that order and drops the code,
since these makers have none.

## What a release has to respect

| Rule | What it says | What it means here |
|---|---|---|
| [Android developer verification](https://developer.android.com/developer-verification) | From 2026-09-30 in Brazil, Indonesia, Singapore and Thailand, everywhere in 2027. The FAQ speaks of phones and tablets so far; `adb` installs are exempt | Register the package and key. A limited account is free (50 devices); a full one is $25 and an ID |
| [Google Play's accessibility policy](https://support.google.com/googleplay/android-developer/answer/10964491) | The service may only be used for declared purposes | The remote's buttons and self-updates would likely fail review: stay on GitHub |
| [TMDB](https://developer.themoviedb.org/docs/faq) | Free for non-commercial use, with its notice and logo | The notice shows on every TV. No ads, no price |
| [Open-Meteo](https://open-meteo.com/en/terms) | Free for non-commercial use, under 10,000 calls a day, credited | The same. Each TV calls from its own address |
| Apple's aerials | Streamed from Apple, no licence for others found | The owner decides whether a public build offers them |
| Scene pictures | tvOS Launcher doesn't state their source (NOTICE) | Find it, or replace them, before a release |
| Samsung certificate | Ends 2027-01-01 | TODO.md §11 |

This is a reading of public pages, not legal advice.

## What was tested

- The drivers against pretend devices (`tools/HomeDriversTest.java`): find, read, set, rooms, a wrong certificate, a password,
  a device that stops answering, an address that isn't in the home.
- People, keys from a phone, Welly's words and the LG and Samsung side: `PeopleTest`, `KeyKindTest`, `WellyWordsTest`,
  `web-devices-test.js`.
- The LG and Samsung app in a browser with the arrow keys: setup, adding a person, the Home tab, Add Accessory, rename, room, remove.
- Both packages built with `--generic` and searched for private values.
- 28 catalogues, every key.

## What is left before a release

| Left | Who |
|---|---|
| The Home tab, Add Accessory and setup on a real TV: smoothness, TalkBack, one right-to-left language | Claude, with the TV on |
| A real device from each maker. Until then say "should work with" | The owner, or testers |
| One person who has never seen Welly sets it up without help | The owner |
| Developer verification; the aerials; the scene pictures' source | The owner |
| Version, packages, notes, release (TODO.md §12) | Claude, after the owner's yes |
