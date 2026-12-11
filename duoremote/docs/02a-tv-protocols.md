# Phase 2a: How an iPhone can control the TV

The TV is a TCL Google TV running mahitTV as its home screen. There are four realistic ways to drive it from an
iPhone. DuoRemote v1 uses the first; the others are written down so the next steps are clear.

Confidence: **code** = read in mahitTV's source here; **documented** = public protocol docs/open-source clients;
**inferred** = reasoned, not tried on this TV.

## 1. mahitTV Phone Remote (HTTP) — used by DuoRemote v1

Source: `free-my-tv/app/src/io/freemytv/PhoneRemote.java` (**code**).

- Turned on in mahitTV: *Settings › System › Phone Remote*. The TV shows a QR code holding
  `http://<TV's LAN IP>:<port>/<secret>`.
- Port 7070 (or the next free one up to 7079). The secret is 128 random bits (32 hex characters) and is the only
  credential: no pairing step. *Forget Phones* makes a new secret, so old phones stop working.
- Plain HTTP, answered **only** for phones with a private IPv4 address (10/8, 172.16/12, 192.168/16).
- `GET /<secret>` → the web remote page. `POST /<secret>/<key>` with an empty body → `204` (done) or `400`.
  Keys: `up down left right ok hold enter back home play volup voldown mute`.
- `POST /<secret>/text` with a UTF-8 body (≤ 1 KB; printable ASCII is kept, ≤ 200 characters) types into the
  focused field.
- Wrong or old secret → `404`. That is how the app knows it must be paired again.

Why v1 uses it: it already runs on the user's TV, needs no new code on the TV, cannot change any TV setting, and the
secret can be revoked from the TV. The iPhone side is a few `URLSession` POSTs.

iOS needs: `NSLocalNetworkUsageDescription` (the Local Network prompt) and `NSAppTransportSecurity →
NSAllowsLocalNetworking` (plain HTTP to a LAN address). The secret is a credential, so DuoRemote keeps the URL in
the Keychain and never logs it.

Gaps: no way to read state back (volume level, what's playing), no app launching, no screen picture. Mirror mode
needs one more endpoint on the TV (see §5).

## 2. Android TV Remote protocol v2 — the Google TV remote's own protocol

What Google Home's and the Google TV app's phone remotes use (**documented**: open-source clients such as
`androidtvremote2` (Python) and `androidtv-remote` (Node) describe it).

- Service: *Android TV Remote Service* (`com.google.android.tv.remote.service`), present on Google TV.
  Advertised over Bonjour as `_androidtvremote2._tcp`.
- **Pairing, port 6467, TLS.** The phone presents a self-signed client certificate. Length-prefixed protobuf
  `PairingMessage`s: PairingRequest(service name, client name) → PairingOption(HEXADECIMAL, 6 symbols, role INPUT)
  → Configuration → the TV shows a 6-character hex code → the phone sends PairingSecret =
  SHA-256(client RSA modulus, client exponent, server modulus, server exponent, the code's last 4 hex digits); the
  code's first byte is a check value.
- **Remote, port 6466, TLS** with the same certificate. `RemoteMessage`s: Configure, SetActive, Ping (the phone
  must answer every ping or the TV drops it), `RemoteKeyInject(key_code, direction SHORT | START_LONG | END_LONG)`
  with Android key codes, `RemoteImeBatchEdit` for text, `RemoteAppLinkLaunchRequest(app_link)` to open apps
  (e.g. `https://www.netflix.com/title`), volume level reports.
- Pros: works on any Google TV, even with mahitTV off; real long presses; app launching; volume read-back.
- Cons on iOS: iOS has no API to *make* an X.509 certificate, so the app needs a hand-rolled DER encoder or Apple's
  `swift-certificates` package, then a `SecIdentity` in the Keychain and `Network.framework` TLS with
  `sec_protocol_options_set_local_identity`. Protobuf framing by hand (or `swift-protobuf`). Roughly 600–900 lines.
- **Plan:** DuoRemote v2's "universal Google TV" transport, behind the same `TV` interface, so the UI doesn't change.

## 3. ADB over the network (port 5555)

The TV already has network ADB on: mahitTV itself talks to the TV's ADB on 127.0.0.1 with its own key (`Adb.java`,
**code**), and the computer installs builds over `adb connect <IP>:5555`.

- Protocol: `CNXN` → `AUTH` (RSA token signing with the phone's key; the TV shows *Allow USB debugging?* once) →
  `OPEN "shell:..."` / `WRTE` / `CLSE`. Android 11+ *Wireless debugging* adds TLS and SPAKE2 pairing codes (**documented**).
- Gives everything: `input keyevent`, `am start` (apps), `screencap -p` (a picture of the screen), and
  `screenrecord --output-format=h264 -` (a live H.264 stream, as scrcpy does), decodable on iOS with VideoToolbox.
- Cons: an ADB key is a **full shell on the TV**. Putting one on a phone widens what a lost phone can do far more than
  the Phone Remote's secret does. There is no maintained Swift ADB client, so it would be ~800+ lines including RSA
  signing in Android's custom public-key format. DRM video (Netflix, Prime) shows black in `screencap` and
  `screenrecord` (**documented** Android behavior: secure surfaces are excluded).
- **Plan:** not for v1. If ever used, only for mirror mode, with the user's explicit OK, and the key in the Keychain
  with `kSecAttrAccessibleWhenUnlockedThisDeviceOnly`.

## 4. Others looked at

| Way | What it can do | Verdict |
|---|---|---|
| Google Cast (port 8009, CASTV2) + DIAL (port 8008) | Launch cast apps, control a cast session's playback | Not a remote: no arrows/OK/Home. Maybe later for "open YouTube". |
| TCL's own app protocol (TCL Home / T-Cast) | Keys, input switching | Proprietary, undocumented; not worth reverse engineering when §1 and §2 exist. |
| Matter Casting (Matter 1.3 "Casting Video Player") | Keys, app launch, media | Google TV's support is partial and needs a Matter commissioner; **inferred** too early. Good fit for the "whole home" phase. |
| HDMI-CEC | — | Needs a device on HDMI. Not from a phone. |
| Infrared | — | iPhones have no IR blaster. |
| Apple's own Remote (Control Center) | Apple TV / AirPlay TVs only | Can't drive a Google TV. Used only as the design reference. |

## 5. Screen picture for mirror mode

| Source | Latency | DRM apps | Work needed |
|---|---|---|---|
| **mahitTV `GET /<secret>/screen`** (new): the TV runs `screencap` through its own ADB, scales to ~960 px wide, answers a JPEG | ~0.3–0.8 s a frame (**inferred**) | Black | ~40 lines in `PhoneRemote.java`, same secret and private-address checks. **Chosen**: DuoRemote already polls it and shows an honest "needs a mahitTV update" state until it exists. |
| ADB `screenrecord` H.264 stream from the phone | ~100–200 ms | Black | A Swift ADB client + VideoToolbox. Later, if the stills feel too slow. |
| HDMI capture | Real time | Shows (HDCP permitting) | Extra hardware. No. |

Netflix and other DRM apps will show black in any software mirror. The mirror then shows *what's playing* (title,
art) instead, which mahitTV already knows (`NowPlaying`), as a later endpoint.

## Home-wide future (after the TV)

- **Mac:** a tiny menu-bar helper on the Mac advertising `_duoremote._tcp` over Bonjour, taking the same key words
  (arrows → arrow keys, play → media key, volume) and serving a screenshot for mirror mode (ScreenCaptureKit).
- **Lights, plugs, locks:** HomeKit framework (also reaches Matter devices the user added to Apple Home).
- One `Device` list in the app's top-left menu, like Apple's Remote lists TVs.
