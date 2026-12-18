# Duo Remote

A TV remote for the iPhone Duo, in the style of the Control Center Apple TV Remote, that changes shape with the
fold. First target: the TCL Google TV running Welly (`../free-my-tv`). Later: the Mac and the rest of the home.

| Posture | What you see |
|---|---|
| Closed (outer screen) | One-handed remote: touch pad, Back, Home, Play/Pause, volume |
| Open flat, portrait | The TV's picture on top, the full remote below |
| Open flat, landscape | The TV's picture large on the left, the remote in a column on the right |
| Half-open, like a laptop | The TV's picture on the standing half, a small remote on the lying half (DuoBook-style) |
| Half-open, like a book | The picture on the left page, the remote on the right |
| Any other iPhone | The plain remote |

## Watch

The TV menu's *Watch…* opens a sheet with Keep Watching (tap one to pick it up on the TV, at the point it was left),
the TV's apps, and *Move What's Playing* to the other Wellys that TV is paired with (Settings › System › Other TVs). It calls
Welly's ToolServer (port 7080, the same secret as Phone Remote): `watch_tab`, `play_here`, `move_to_tv`.

## Pairing

On the TV: Welly › Settings › System › Phone Remote. Scan its QR code in Duo Remote (or paste the address under
it). The address holds a secret, so the app keeps it in the Keychain. This folder lives in Welly's repository
(`duoremote/`) since PR 84; the TV's side is in `../app`. *Forget Phones* on the TV cuts every phone off.

## Build

Needs Xcode 27.1+ (the iPhone Duo SDK). Open `DuoRemote.xcodeproj`, pick the iPhone Duo simulator, Run. Files dropped
into `DuoRemote/` join the target by themselves.

Logic self-check, no Xcode needed:

```bash
swiftc DuoRemote/PhoneRemoteAddress.swift DuoRemote/WakeOnLan.swift Tests/main.swift -o /tmp/addr && /tmp/addr
```

## Research

- `docs/01-tooling.md`: what's installed, what's missing, disk space
- `docs/02a-tv-protocols.md`: every way to control the TV, and which one v1 uses
- `docs/02b-iphone-duo-apis.md`: Apple's iPhone Duo APIs (hinge, postures, reserved regions, ArrangementView)
- `docs/03-netflix-on-iphone-duo.md`: how Netflix adapts to the fold, and what Duo Remote copies
- `docs/04-design.md`: the design and how each posture is built
- `docs/05-verification.md`: what was checked in the iPhone Duo simulator, with screenshots
