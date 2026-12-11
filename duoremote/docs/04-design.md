# Phases 4–5: Design and build

## The reference: the Control Center Apple TV Remote

What it does, and what Duo Remote keeps:

- **A big touch surface** instead of arrow keys. Swipe to move, tap to select, hold for more. Kept as `Clickpad`:
  one arrow per ~20 % of the pad's short side, so a short swipe is one step and a long drag several; a tap is OK;
  550 ms without moving is mahitTV's `hold` (long-press OK). A soft light follows the finger, and every step ticks the
  Taptic Engine (`.sensoryFeedback(.selection)`).
- **Few round buttons under it**: Back, TV (Home), Play/Pause, Mute, plus a volume rocker. Kept, laid out the same
  way, in a 2 × 2 grid with the rocker beside it. A keyboard button types into the TV's focused field.
- **The TV's name at the top** as a menu (Apple's lists TVs). Kept as `TVMenu`, with a status dot: green connected,
  orange unreachable, red "the TV forgot this phone", gray not paired.
- Always dark, like Apple's remote: the remote is used in a dark room in front of a bright screen.

## iOS 26 / Liquid Glass, with restraint

- Glass is for the **controls only**: the round buttons (`.buttonStyle(.glass)`, `.buttonBorderShape(.circle)`), the
  volume capsule and the TV menu (`.glassEffect(.regular.interactive())`). Buttons that sit together share a
  `GlassEffectContainer`, so neighbors blend like one piece of glass.
- The touch pad is **not** glass: it's a quiet near-black surface (white 11 %), as in Apple's remote. Glass there
  would fight the finger light.
- One accent: blue, only on the Pair button. Everything else is white on black at a few opacities.
- Motion: `.smooth` springs only, 0.2–0.35 s. Layout changes cross-fade with a 2 % scale, so folding feels like one
  remote changing shape, not a new screen.
- Accessibility: every button has a label. VoiceOver users get the touch pad as one element: double-tap is OK, swipe up
  or down moves up/down (adjustable), and actions are spoken. Targets are ≥ 56 pt (Apple's minimum is 44).

## Postures (from the Netflix study, docs/03)

Layout follows the hinge **status** and the **crease** (`.division` reserved region), never the raw angle:

| Hinge status | Screen | Layout | File |
|---|---|---|---|
| none (regular iPhone) | — | `TallRemote` / `WideRemote`: the plain remote | DuoLayouts.swift |
| `.closed` | outer, 466 × 678 pt | `CoverRemote`: pad on top, Back / Home / Play and volume in one row, all in thumb reach | |
| `.fullyOpen`, portrait | inner | `OpenTall`: the TV's picture on top (≤ 30 % of the height), the full remote below | |
| `.fullyOpen`, landscape | inner | `OpenWide`: the picture large on the leading side, the controls in a trailing column (Netflix's side controls) | |
| `.partiallyOpen`, crease across | inner, laptop | `LaptopMirror`: **mirror mode**. The picture on the standing half, a small remote on the lying half | |
| `.partiallyOpen`, crease down | inner, book | `BookRemote`: the picture on the left page, the remote on the right | |
| `.partiallyOpen`, no crease | — | falls back to `CoverRemote` (fits any screen) | Hinge.swift |

Rules kept everywhere:

- **Nothing on the crease.** The folded layouts measure the crease rectangle and leave it empty; controls move as one
  block with a 16 pt gutter on each side.
- **Same controls in every pose.** Only their size and arrangement change.
- **Nothing reconnects when you fold.** The `TV` object, the pairing and the open sheets live in `DuoRoot`, above every
  layout. iOS 27 moves the same scene between screens and resizes it, so state survives.
- **The angle is only an effect**: half-open, the touch pad's edge glows, strongest at 90° and gone by 180°
  (`Fold.glow`).

## Mirror mode (the DuoBook idea)

Half-open like a laptop, the standing half shows the TV's screen and the lying half is the remote, the way DuoBook
shows the Mac's screen above its keyboard and trackpad. Netflix adds a faint reflection of the picture under its
controls; Duo Remote does the same (`Reflection`: the frame flipped, blurred 30 pt, 16 % opacity, fading out).

The picture comes from `GET <base>/screen` on the TV (docs/02a §5), polled about three times a second while the
inner screen shows. Today's mahitTV answers 404 there, and the picture area says so in plain words ("The TV's picture
needs a newer mahitTV") while the remote keeps working. DRM apps (Netflix, Prime Video) will show black in any
software mirror.

## Files

| File | What |
|---|---|
| `DuoRemoteApp.swift` | Entry; owns the one `TV` |
| `TV.swift` | Phone Remote client: keys, text, mirror polling; the address in the Keychain |
| `PhoneRemoteAddress.swift` | Validates a scanned/pasted address (private IPv4, port, 32 hex). Self-check in `Tests/main.swift` |
| `Hinge.swift` | `onHingeChange` + `reservedRegions(kind: .division)` → `Fold` |
| `DuoLayouts.swift` | `DuoRoot` and one view per posture; `MirrorView`, `Reflection` |
| `RemoteParts.swift` | `Clickpad`, `RemoteButton`, `VolumeRocker`, `ButtonCluster`, `TypeSheet`, `TVMenu`, `LinkNotice` |
| `PairSheet.swift` | QR scanning (VisionKit) or pasting the address |
