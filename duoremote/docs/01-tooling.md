# Phase 1: Tooling

Checked on 2026-12-09, macOS 27.2 (Apple silicon).

| Tool | Needed for | Status |
|---|---|---|
| Xcode 27.1 or newer | iOS 27.1 SDK (the iPhone Duo APIs), building, the simulator | **Missing.** Only the Command Line Tools are installed (`xcode-select -p` → `/Library/Developer/CommandLineTools`). |
| iOS 27.1+ simulator runtime with the **iPhone Duo** device | Running in every posture | **Missing** (comes with Xcode: `xcodebuild -downloadPlatform iOS`). |
| DeviceHub (Xcode 27's simulator app) | Posture buttons under the device: closed, half-open, open | Comes with Xcode 27. Claude's simulator tool can also set postures and hinge angles (`set_posture`). |
| Swift 6.2 (Command Line Tools) | Running the app's logic self-checks without Xcode | Installed (`swift --version` → 6.2.3). `Tests/main.swift` checks the pairing-address validation. |
| xcodegen | — | Not needed: the project file is hand-written with a synchronized folder, so new `.swift` files in `DuoRemote/` join the target on their own. |

## Disk space

The Mac had **5.9 GB free** (460 GB disk, 99 % used). Xcode 27 plus the iOS 27 simulator runtime need about
**30 GB** (the Xcode download expands to ~12 GB, the iOS runtime is ~8–9 GB, plus room to unpack).

Biggest things that can go without losing anything (measured with `du`):

| Folder | Size | What it is |
|---|---|---|
| `~/Library/Caches` | 11 GB | App caches; apps refill them as needed |
| `~/Library/Android/sdk/system-images` | 12 GB | Android emulator system images (the emulator never booted on this Mac) |
| `~/.android/avd` | 5.8 GB | That emulator's virtual phone |
| `~/.cache/uv`, Playwright | 3.8 GB | Python/browser download caches |

Moving these to the Trash needs the owner's OK; it has been asked. mahitTV's `build.sh` needs only `build-tools`
and `platforms` from the Android SDK, not the emulator images.

## Installing Xcode

Xcode comes from the Mac App Store and needs the owner's Apple ID, so **the owner clicks Get** there. After it
lands:

```bash
sudo xcode-select -s /Applications/Xcode.app
xcodebuild -runFirstLaunch
xcodebuild -downloadPlatform iOS
```

Then `xcrun simctl list devicetypes | grep -i duo` should list the iPhone Duo.
