# Phase 6: Verification

Simulator: iPhone Duo (iOS 27.2, runtime `iOS-27-2-iPhone19-4`), Xcode 27.2. The app was built with
`xcodebuild -sdk iphonesimulator` and launched paired to `tools/mock_tv.py` (`-pair <url>`, a DEBUG-only launch argument).
Postures were set with the desktop app's simulator panel (`set_posture`, `rotate`).

| Posture | Layout shown | Screenshot |
|---|---|---|
| Closed (outer screen, 466×678 pt) | Compact remote: TV pill, touch surface, Back / Home / Play / volume | `screens/1-closed.png` |
| Open, portrait (669×951 pt) | Live TV picture on top, touch surface, full button cluster | `screens/2-open-portrait.png` |
| Open, landscape | Picture on the left, remote column on the right | `screens/3-open-landscape.png` |
| Half open 100°, portrait: laptop (mirror mode) | Picture above the crease, crease empty, mini remote below with the reflection | `screens/4-laptop-mirror.png` |
| Half open 100°, landscape: book | Picture on the left page, remote on the right page | `screens/5-book.png` |
| Half open 35°: tent / sharp fold | iOS lights the outer screen; the compact remote shows | `screens/6-tent.png` |

Checked against the stand-in TV's log:

- Taps: Back → `back`, touch-surface tap → `ok`, swipe right → `right` ×4, mini-remote Play → `play`.
- Mirror: `/screen` frames from `tools/sample-tv-screen.jpg` show live in every inner-screen layout.
- The pairing and the picture stayed put through every fold and rotation (no re-pair, no reload).

Fixed during this pass:

- The TV picture's corners weren't rounded (the image drew past its rounded background): now clipped.
- In laptop mode the "Living Room TV" pill wrapped onto two lines; with `lineLimit(1)` it ran off the screen, so it
  moved onto its own row above the mini remote's buttons.
- With the TV gone, the picture said "Can't reach the TV" but the pill's dot stayed green until a key was pressed:
  the picture loop now updates the dot too (checked: dot turns orange).

Also checked:

- The pairing survives a relaunch (Keychain). Note: a build with `CODE_SIGNING_ALLOWED=NO` can't use the simulator's
  Keychain and forgets the TV on every launch; build with `CODE_SIGN_IDENTITY=-` (or Xcode's Run) instead.
- "Can't reach the TV" (stand-in TV stopped) and "No TV paired" both show in the picture panel with a hint below.

Not checked:

- The "needs newer mahitTV" state (the stand-in TV always answered `/screen`; `mock_tv.py --no-screen` tests it).
- Typing (the keyboard sheet), long-press hold, and the QR scanner (the simulator has no camera).
- The real TV: scan the QR code in mahitTV Settings › System › Phone Remote. Mirror mode also needs the planned
  `GET /<secret>/screen` endpoint in mahitTV (docs/02a-tv-protocols.md); until then the app shows "needs newer mahitTV".

Note: `simctl io screenshot` on this device needs `--display=1` (outer) or `--display=3` (inner).
